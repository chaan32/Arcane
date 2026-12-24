# 5초마다 Redis 장부의 키별 120초 창 사용량을 기록한다. 토큰 값은 출력하지 않는다.
import hashlib, json, subprocess, sys, time
out, seconds = sys.argv[1], int(sys.argv[2])
def env(n): return subprocess.check_output(['docker','exec','arcane-worker','sh','-c','printf %%s "$%s"' % n]).decode()
h = {s: hashlib.sha256(env(n).encode()).hexdigest() for s, n in ((1,'RIOT_API_KEY'),(2,'RIOT_API_KEY_2'))}
def zcard(r, k): return int(subprocess.check_output(['docker','exec','arcane-redis','redis-cli','ZCARD',f'arcane:{{riot-match-{r}}}:credential:{h[k]}:requests']).decode().strip() or 0)
rows, end = [], time.time() + seconds
while time.time() < end:
    rows.append({'t': round(time.time()), 'asia1': zcard('asia',1), 'asia2': zcard('asia',2), 'kr1': zcard('kr',1), 'kr2': zcard('kr',2)})
    json.dump(rows, open(out,'w'))
    time.sleep(5)
