# Local training preparation — 2026-12-20

Actual checkout: `/Users/haechan/프로젝트/arcane/Arcane`.
No serving-model installation, Git operations, or remote deployment is performed.

## Observed starting state

- DB: 98 games, 980 participants, 11,477 summoners.
- Three real games: ten labels each; all thirty assignments were unique and matched K/D/A.
- Small Worker collection: two games, twenty MongoDB participants, zero retries; completion event confirmed.
- Seven tests passed, including synthetic training, grouped validation, and loading the model from its backup archive. Synthetic metrics are test-only, not real model accuracy.

## Running job

Container: `arcane-training-prepare`.
Run: `training-20261220`; target: 40,000 validated participant rows.

The job exports labels for existing solo-ranked KR games, requests more games through the existing Kafka Worker, validates labels, trains the existing ExtraTrees model, compares held-out-match error to the current fallback formula, and creates a recovery archive. Requests to the label source are sequential, two seconds apart. Authorization, rate-limit, and other HTTP errors stop the job for inspection; no bypass is attempted.

Complete matches only: ten labels, ten unique DB participants, matching match ID and exact K/D/A; names disambiguate duplicate K/D/A. Ambiguous, incomplete, or unlabeled games are excluded. Existing CSV match completeness is checked before resume.

The target is not silently lowered. Training starts only after the validated target is reached. The existing game collector may wait on Riot limits; this is a long-running job. Its defaults are 200 rankers × 50 recent matches, increasing in bounded rounds only when labels remain insufficient. It uses the existing Worker key-budget logic.

## Observe / resume

```bash
docker logs -f --tail 50 arcane-training-prepare
cat ai/Arcane_AI/artifacts/training-20261220/status.json
wc -l ai/Arcane_AI/data/deeplol_training.csv
```

`COLLECTING_LABELS`, `COLLECTING_GAMES`, `TRAINING`, `BACKING_UP`, `COMPLETED`, or `FAILED` describes the phase. A submitted Kafka job is not completion. If `FAILED`, inspect `error` and Worker logs before resuming. A failed Worker job ID is retained; do not blindly relaunch jobs.

After an interruption, with Docker and dependencies running:

```bash
docker start arcane-training-prepare
```

CSV and raw label responses are persisted on the host. Finished match labels are reused. A file lock prevents concurrent exporters. Pending Kafka job IDs are retained and retained completion messages are checked on resume. Do not manually edit the CSV or delete Kafka history during a run.

Stopping only the preparation container does not cancel a Kafka collection job already executing in Worker.

## Output locations (relative to actual checkout)

- `ai/Arcane_AI/data/deeplol_training.csv`
- `ai/Arcane_AI/data/raw_labels/`
- `ai/Arcane_AI/artifacts/training-20261220/status.json`
- After completion: `deeplol_score_model.joblib`, `metrics.json`, `evaluation.json`, `feature_importance.csv`, `requirements.lock.txt` in that artifact directory.
- After completion: `backups/ai/training-20261220.tar.gz` and SHA-256 checksum file.

The archive contains the training CSV, trained model, evaluation, dependency versions and relevant source. A model is loaded directly from the archive and its predictions compared with the original before marking completion. Raw label responses remain separately in `data/raw_labels`.

This backup is on the same local disk and inside the checkout: it protects against some accidental artifact edits, not disk failure or deleting the whole project. Copy the completed archive to an independent backup destination for durable recovery.

Evaluation measures approximation of DeepLOL scores, not independently validated player skill. Match-group splitting prevents participants from the same match crossing train/test. Accuracy must be inspected before deploying. The serving `models/` directory is not updated by this job.

## Timeout recovery — 2026-12-20

The first run stopped after 820 labeled rows on an external 30-second read timeout. Existing CSV and raw responses were retained. Connection/timeouts and HTTP 500/502/503/504 now receive at most three attempts, with 5/10-second waits. HTTP 401/403/429 still stop without automatic retry. Four retry tests and six label-matching tests passed; collection resumed using the same container and persisted data.
