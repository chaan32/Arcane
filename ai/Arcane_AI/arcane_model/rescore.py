"""Back up and score pending local participants; legacy zero recovery is opt-in.

Run from the AI service environment with `python -m arcane_model.rescore`.
No Riot requests, participant inserts, or raw MongoDB modifications are made.
"""
from __future__ import annotations

import argparse
import json
import math
import os
from datetime import datetime, timezone
from decimal import Decimal
from pathlib import Path
from urllib.request import Request, urlopen

from arcane_dataset.config import load_config
from arcane_dataset.db import ArcaneDatabase
from arcane_model.features import NUMERIC_FEATURES, CATEGORICAL_FEATURES


def http_json(url, payload=None):
    body = None if payload is None else json.dumps(payload, allow_nan=False).encode()
    request = Request(url, data=body, headers={"Content-Type": "application/json", "X-Require-Model": "true"})
    with urlopen(request, timeout=60) as response:
        return json.load(response)


def validate_scores(results, expected_ids):
    if not isinstance(results, list) or len(results) != len(expected_ids):
        raise ValueError("Incomplete AI batch")
    scores = {}
    for result in results:
        key, score = result.get("itemId"), result.get("score")
        if key not in expected_ids or key in scores or isinstance(score, bool) or not isinstance(score, (int, float)) or not math.isfinite(score) or not 0 <= score <= 100:
            raise ValueError("Invalid AI batch identity or score")
        scores[key] = math.floor(score + 0.5)
    return scores


def feature_value(value):
    if isinstance(value, bytes):
        return int.from_bytes(value, "big")
    if isinstance(value, Decimal):
        return float(value)
    return value


def run(args):
    url = args.ai_url.rstrip("/")
    health = http_json(url + "/health")
    if health.get("model_loaded") is not True:
        raise RuntimeError("A loaded regression model is required")
    predicate = "(p.our_score IS NULL OR p.our_score=0)" if args.include_legacy_zero else "p.our_score IS NULL"
    info_fields = {"game_duration", "game_end_timestamp", "queue_id", "game_mode"}
    columns = ",".join(("m." if name in info_fields else "p.") + name for name in NUMERIC_FEATURES + CATEGORICAL_FEATURES)
    with ArcaneDatabase(load_config().db).connect() as connection:
        with connection.cursor() as cursor:
            cursor.execute(f"SELECT COUNT(*) AS targets, COALESCE(MAX(p.id),0) AS max_id FROM match_participant p WHERE {predicate}")
            plan = cursor.fetchone()
        print(json.dumps({"apply": args.apply, **plan}), flush=True)
        if not args.apply:
            return
        if args.backup_dir is None:
            raise ValueError("--backup-dir is required for --apply")
        directory = Path(args.backup_dir)
        directory.mkdir(parents=True, exist_ok=False)
        manifest = {**plan, "started_at": datetime.now(timezone.utc).isoformat(), "include_legacy_zero": args.include_legacy_zero, "model_health": health}
        (directory / "manifest.json").write_text(json.dumps(manifest, indent=2))
        last_id, updated, inspected = 0, 0, 0
        with (directory / "scores-before.jsonl").open("x") as backup:
            while True:
                with connection.cursor() as cursor:
                    cursor.execute(f"SELECT p.id,p.our_score,p.team_luck_score,{columns} FROM match_participant p JOIN match_info m ON m.id=p.match_id WHERE {predicate} AND p.id>%s AND p.id<=%s ORDER BY p.id LIMIT %s", (last_id, plan["max_id"], args.batch_size))
                    rows = cursor.fetchall()
                if not rows:
                    break
                items = [{"itemId": str(row["id"]), "features": {key: feature_value(row[key]) for key in NUMERIC_FEATURES + CATEGORICAL_FEATURES}} for row in rows]
                scores = validate_scores(http_json(url + "/predict/batch", {"items": items}), {item["itemId"] for item in items})
                # Durable undo data must precede any database mutation.
                for row in rows:
                    backup.write(json.dumps({key: row[key] for key in ("id", "our_score", "team_luck_score")} | {"new_score": scores[str(row["id"])]}) + "\n")
                backup.flush()
                os.fsync(backup.fileno())
                connection.begin()
                try:
                    changed = 0
                    with connection.cursor() as cursor:
                        for row in rows:
                            score = scores[str(row["id"])]
                            changed += cursor.execute("UPDATE match_participant SET our_score=%s,team_luck_score=%s WHERE id=%s AND our_score <=> %s AND team_luck_score <=> %s", (score, score, row["id"], row["our_score"], row["team_luck_score"]))
                    connection.commit()
                except BaseException:
                    connection.rollback()
                    raise
                updated += changed
                inspected += len(rows)
                last_id = rows[-1]["id"]
                print(json.dumps({"inspected": inspected, "updated": updated, "last_id": last_id}), flush=True)
        manifest.update(updated=updated, inspected=inspected, completed_at=datetime.now(timezone.utc).isoformat())
        (directory / "result.json").write_text(json.dumps(manifest, indent=2))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ai-url", default="http://ai-server:8864")
    parser.add_argument("--batch-size", type=int, default=500)
    parser.add_argument("--include-legacy-zero", action="store_true")
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--backup-dir")
    args = parser.parse_args()
    if not 1 <= args.batch_size <= 1000:
        parser.error("batch-size must be between 1 and 1000")
    run(args)


if __name__ == "__main__":
    main()
