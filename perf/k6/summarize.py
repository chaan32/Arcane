#!/usr/bin/env python3
"""results/<TEST_RUN_ID>/ 의 k6 요약 JSON을 보고서 표 행으로 바꾼다. 사용: python3 -I summarize.py [결과 폴더]"""
import json
import sys
from pathlib import Path

root = Path(__file__).resolve().parent / 'results'
folder = Path(sys.argv[1]) if len(sys.argv) > 1 else max(root.iterdir(), key=lambda p: p.name)
print(f'<!-- {folder} -->')
print('| 측정 항목 | 목표 부하 / 측정 시간 | 실제 처리량 RPS | p50 (ms) | p95 (ms) | p99 (ms) | 실패율 % / `dropped_iterations` 건 | 응답 크기 p95 KB | 응답 내용 검사 실패 % |')
print('| --- | --- | --- | --- | --- | --- | --- | --- | --- |')
for line in (folder / 'index.tsv').read_text(encoding='utf-8').splitlines():
    number, label, load = line.split('\t')
    path = folder / f'{number}.json'
    if not path.exists():
        continue
    m = json.loads(path.read_text(encoding='utf-8'))['metrics']
    duration, failed = m['http_req_duration'], m['http_req_failed']
    total = failed['passes'] + failed['fails']
    fail_rate = 100 * failed['passes'] / total if total else 0
    dropped = m.get('dropped_iterations', {}).get('count', 0)
    checks = m['checks']
    check_total = checks['passes'] + checks['fails']
    check_fail = 100 * checks['fails'] / check_total if check_total else 0
    size = m.get('response_size_kib', {}).get('p(95)')
    print(f"| {label} | {load} | {m['http_reqs']['rate']:.2f}/s | {duration['med']:.2f} | {duration['p(95)']:.2f} | "
          f"{duration['p(99)']:.2f} | {fail_rate:.2f}% / {dropped} | {'-' if size is None else f'{size:.2f}'} | {check_fail:.2f}% |")
