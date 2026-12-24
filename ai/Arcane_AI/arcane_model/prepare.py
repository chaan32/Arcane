"""Resumable local data preparation. Does not install a model in the serving process."""
from __future__ import annotations
import argparse, csv, hashlib, json, math, os, subprocess, sys, tarfile, time, uuid
from collections import defaultdict
from datetime import datetime, timezone
from pathlib import Path
import requests
from kafka import KafkaProducer, KafkaConsumer, TopicPartition
from arcane_dataset.config import load_config
from arcane_dataset.db import ArcaneDatabase, CSV_COLUMNS, normalize_name, pick_csv_columns
from arcane_dataset.collect import _merge_label

# Docker에서는 /app, 테스트에서는 저장소의 ai/Arcane_AI
APP_DIR=Path(__file__).resolve().parent.parent
from arcane_dataset.deeplol import DeepLolCrawler


def write_json(path, value):
    temp = path.with_suffix('.tmp')
    temp.write_text(json.dumps(value, ensure_ascii=False, indent=2), encoding='utf-8')
    temp.replace(path)


def strict_rows(card, candidates):
    # Require a complete, unambiguous ten-player match. No fuzzy label assignment.
    if len(candidates) != 10 or len(card.participants) != 10:
        return []
    if any(row['match_riot_id'] != card.match_riot_id for row in candidates):
        return []
    result, seen = [], set()
    for detail in card.participants:
        if not math.isfinite(detail.score) or not 0 <= detail.score <= 100:
            return []
        matches = [r for r in candidates if all(
            r.get(k) is not None and getattr(detail, k) is not None
            and int(r[k]) == getattr(detail, k) for k in ('kills', 'deaths', 'assists'))]
        named = [r for r in matches if detail.game_name and detail.tag_line
                 and normalize_name(r['game_name']) == normalize_name(detail.game_name)
                 and normalize_name(r['tag_line']) == normalize_name(detail.tag_line)]
        matches = named or matches
        if len(matches) != 1 or matches[0]['match_participant_id'] in seen:
            return []
        row = matches[0]
        seen.add(row['match_participant_id'])
        result.append(pick_csv_columns(_merge_label(card, row, detail.score, detail.rank, detail.participant_index)))
    return result


def request_games(state, save, rankers):
    servers = os.environ['KAFKA_BOOTSTRAP_SERVERS']
    topics = ['arcane.dataset.collect.completed', 'arcane.dataset.collect.failed']
    consumer = KafkaConsumer(bootstrap_servers=servers, group_id=None,
                            enable_auto_commit=False, value_deserializer=lambda b: json.loads(b))
    partitions = [TopicPartition(t, p) for t in topics for p in (consumer.partitions_for_topic(t) or set())]
    if not partitions:
        raise RuntimeError('Dataset result topics are unavailable')
    consumer.assign(partitions)
    # Re-read retained results on restart so a completed job is never submitted twice.
    consumer.seek_to_beginning(*partitions)
    job = state.get('pending_job')
    if not job:
        job = 'dataset-' + str(uuid.uuid4())
        event = {'eventId': str(uuid.uuid4()), 'jobId': job, 'jobKey': 'dataset:collect:all',
                 'requestedBy': None, 'requestedAt': datetime.now(timezone.utc).replace(tzinfo=None).isoformat(),
                 'traceId': uuid.uuid4().hex[:13], 'payload': {'region': 'KR', 'rankingKey': 'ranking:all',
                 'rankerLimit': rankers, 'matchCount': 50, 'queueId': 420, 'saveMysql': True, 'saveMongo': True}}
        producer = KafkaProducer(bootstrap_servers=servers, value_serializer=lambda v: json.dumps(v).encode())
        # Persist before publishing: restart waits for this ID rather than launching duplicate collection.
        state.update(pending_job=job, phase='COLLECTING_GAMES', ranker_limit=rankers)
        save()
        producer.send('arcane.dataset.collect.requested', key=job.encode(), value=event).get(timeout=20)
        producer.close()
        print('Dataset job submitted:', job, 'rankers:', rankers, flush=True)
    deadline = time.monotonic() + 6 * 3600
    next_report = 0
    try:
        while time.monotonic() < deadline:
            for records in consumer.poll(timeout_ms=10000).values():
                for record in records:
                    if record.value.get('jobId') != job:
                        continue
                    if record.topic.endswith('.failed'):
                        raise RuntimeError('Worker dataset job failed: ' + str(record.value.get('message', record.value.get('reason', 'see Worker logs'))))
                    state.setdefault('completed_jobs', []).append(job)
                    state.pop('pending_job', None)
                    state['next_ranker_limit'] = rankers * 2
                    save()
                    print('Dataset job complete:', job, flush=True)
                    return
            if time.monotonic() >= next_report:
                print('Waiting for Worker:', job, flush=True)
                next_report = time.monotonic() + 60
    finally:
        consumer.close()
    raise RuntimeError('Worker exceeded six-hour wait; pending job retained for resume')


def fetch_label_response(session, mid, sleep=time.sleep):
    for attempt in range(3):
        try:
            response = session.get('https://b2c-api-cdn.deeplol.gg/match/match-cached',
                                   params={'match_id': mid, 'platform_id': 'KR'}, timeout=30)
            if response.status_code in (500, 502, 503, 504) and attempt < 2:
                print('Label server unavailable; retry:', mid, attempt + 1, flush=True)
                sleep(5 * (attempt + 1))
                continue
            return response
        except (requests.Timeout, requests.ConnectionError):
            if attempt == 2:
                raise
            print('Label connection timeout; retry:', mid, attempt + 1, flush=True)
            sleep(5 * (attempt + 1))
    raise RuntimeError('Label retry exhausted')


def collect_labels(db, csv_path, raw_dir, state, save, target):
    grouped = defaultdict(list)
    for row in db.fetch_all_match_participants():
        if str(row['match_riot_id']).startswith('KR_') and int(row.get('queue_id') or 0) == 420:
            grouped[row['match_riot_id']].append(row)
    existing = set()
    if csv_path.exists():
        with csv_path.open() as f:
            saved = list(csv.DictReader(f))
        groups = defaultdict(list)
        for r in saved: groups[r['match_riot_id']].append(r)
        if any(len(v) != 10 or len({r['match_participant_id'] for r in v}) != 10 for v in groups.values()):
            raise RuntimeError('Incomplete or duplicate CSV match; inspect before resume')
        existing = set(groups)
    state.update(phase='COLLECTING_LABELS', candidate_matches=len(grouped), labeled_rows=len(existing)*10)
    save()
    crawler = DeepLolCrawler()
    skipped = set(state.get('skipped_matches', []))
    with requests.Session() as session, csv_path.open('a', newline='') as output:
        writer = csv.DictWriter(output, fieldnames=CSV_COLUMNS)
        if csv_path.stat().st_size == 0:
            writer.writeheader()
        for mid, rows in grouped.items():
            if mid in existing or mid in skipped:
                continue
            if len(existing)*10 >= target:
                break
            raw = raw_dir / (mid + '.json')
            if raw.exists():
                body = json.loads(raw.read_text())
            else:
                # Sequential requests with an interval; stop on authorization/rate-limit errors.
                time.sleep(2)
                response = fetch_label_response(session, mid)
                if response.status_code == 404:
                    skipped.add(mid); state['skipped_matches']=sorted(skipped); save(); continue
                response.raise_for_status()
                body = response.json()
                write_json(raw, body)
            card = crawler._parse_api_match(0, 'https://www.deeplol.gg/', None, body)
            # Only use the explicitly requested match; reject contradictory IDs.
            if card.match_riot_id and card.match_riot_id != mid:
                raise RuntimeError('Response match ID mismatch')
            card.match_riot_id = mid
            labeled = strict_rows(card, rows)
            if not labeled:
                skipped.add(mid)
                state['skipped_matches'] = sorted(skipped)
                save()
                continue
            writer.writerows(labeled); output.flush(); os.fsync(output.fileno())
            existing.add(mid)
            state['labeled_rows'] = len(existing)*10
            save()
            if len(existing) % 10 == 0:
                print('Validated labeled rows:', state['labeled_rows'], flush=True)
    return len(existing)*10


def train_and_backup(args, csv_path, output, state, save):
    import joblib, numpy as np, pandas as pd
    from arcane_model.train import clean_training_frame, split_by_match, evaluate
    from arcane_model.features import default_feature_spec
    state['phase']='TRAINING'; save()
    model=output/'deeplol_score_model.joblib'
    subprocess.run([sys.executable,'-m','arcane_model.train','--input',str(csv_path),
                    '--model-output',str(model),'--metrics-output',str(output/'metrics.json'),
                    '--feature-importance-output',str(output/'feature_importance.csv'),
                    '--min-rows',str(args.target_rows)],check=True)
    frame=clean_training_frame(pd.read_csv(csv_path)); spec=default_feature_spec()
    train,test=split_by_match(frame,spec,0.2,42)
    assert set(train.match_riot_id).isdisjoint(test.match_riot_id)
    artifact=joblib.load(model)
    features=spec.numeric_features+spec.categorical_features
    predictions=np.clip(artifact['pipeline'].predict(test[features]),0,100)
    # Importing main does not start its HTTP/Kafka startup hooks.
    from main import fallback_score
    baseline=[fallback_score(r) for r in test.to_dict('records')]
    report={'model':evaluate(test.source_score,predictions),'fallback':evaluate(test.source_score,baseline),
            'train_matches':int(train.match_riot_id.nunique()),'test_matches':int(test.match_riot_id.nunique()),
            'match_overlap':0,'target_rows':args.target_rows,'rows':len(frame),
            'scope':'DeepLOL score approximation, not an independent player-skill ground truth',
            'deployed':False}
    write_json(output/'evaluation.json',report)
    with (output/'requirements.lock.txt').open('w') as lockfile:
        subprocess.run([sys.executable,'-m','pip','freeze'],stdout=lockfile,check=True)
    state['phase']='BACKING_UP'; save()
    backup=Path(args.backup);backup.mkdir(parents=True,exist_ok=True)
    archive=backup/(output.name+'.tar.gz')
    temp=archive.with_suffix('.partial')
    with tarfile.open(temp,'w:gz') as tar:
        tar.add(output,arcname='artifacts');tar.add(csv_path,arcname='data/deeplol_training.csv')
        tar.add(APP_DIR/'main.py',arcname='source/main.py')
        tar.add(APP_DIR/'requirements.txt',arcname='source/requirements.txt')
        tar.add(Path(__file__).parent,arcname='source/arcane_model',filter=lambda t: None if '__pycache__' in t.name else t)
        tar.add(APP_DIR/'arcane_dataset',arcname='source/arcane_dataset',filter=lambda t: None if '__pycache__' in t.name else t)
    temp.replace(archive)
    digest=hashlib.sha256()
    with archive.open('rb') as f:
        for chunk in iter(lambda:f.read(1024*1024),b''):digest.update(chunk)
    archive.with_suffix('.sha256').write_text(digest.hexdigest()+'  '+archive.name+'\n')
    with tarfile.open(archive,'r:gz') as tar:
        member=tar.extractfile('artifacts/deeplol_score_model.joblib')
        restored=joblib.load(member)
        np.testing.assert_allclose(restored['pipeline'].predict(test[features].head(10)), artifact['pipeline'].predict(test[features].head(10)))
    state.update(phase='COMPLETED',backup=str(archive),model=str(model),evaluation=report)
    save();print(json.dumps(state,ensure_ascii=False),flush=True)


def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--target-rows',type=int,default=40000)
    parser.add_argument('--run-id',required=True)
    parser.add_argument('--backup',default='/backup')
    args=parser.parse_args()
    data=APP_DIR/'data';data.mkdir(exist_ok=True)
    output=Path('/artifacts')/args.run_id;output.mkdir(parents=True,exist_ok=True)
    state_path=output/'status.json'
    state=json.loads(state_path.read_text()) if state_path.exists() else {'target_rows':args.target_rows}
    def save():
        state['updated_at']=datetime.now(timezone.utc).isoformat();write_json(state_path,state)
    raw=data/'raw_labels';raw.mkdir(exist_ok=True)
    csv_path=data/'deeplol_training.csv'
    # Prevent two preparation jobs from appending the same dataset.
    import fcntl
    with (data/'.prepare.lock').open('w') as lock:
        fcntl.flock(lock,fcntl.LOCK_EX|fcntl.LOCK_NB)
        try:
            if state.get('phase')=='COMPLETED':return
            state.pop('error', None)
            db=ArcaneDatabase(load_config().db)
            for _ in range(4):
                if state.get('pending_job'):
                    request_games(state,save,state['ranker_limit'])
                count=collect_labels(db,csv_path,raw,state,save,args.target_rows)
                if count>=args.target_rows:
                    train_and_backup(args,csv_path,output,state,save);return
                request_games(state,save,state.get('next_ranker_limit',200))
            raise RuntimeError('Target not reached after bounded collection rounds; resume after inspection')
        except Exception as error:
            state.update(phase='FAILED',error=f'{type(error).__name__}: {error}');save();raise

if __name__=='__main__':main()
