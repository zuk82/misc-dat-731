"""Check what the D14 class name 'hold' actually measures at synthetic boundaries."""
import gzip,json,sys
from pathlib import Path
def inspect(p):
    rows=[r for r in map(json.loads,gzip.open(p,'rt')) if '-hold-' in r['id'] and not r['id'].startswith('warmup')]
    assert len(rows)==len({r['id'] for r in rows})==120
    count=[0]*6
    for r in rows:
        ev=[e for e in r['events'] if e[2]=='send']
        prompt,=[e[5] for e in ev if e[1]=='turn']
        assert prompt=='Pratinjau hitung 64 tambah 6 dan cari di web batu'
        flags=[any(e[1]=='model' and e[6]==prompt for e in ev),
            any(e[1]=='web' and '64 tambah 6' in e[5] for e in ev),
            any(e[1]=='adapter' for e in ev),
            any(e[1]=='update' and 'https://' in e[5] for e in ev),
            any(prompt==text and eligible for _,text,eligible in r['history']),
            any('https://' in text and eligible for _,text,eligible in r['history'])]
        count=[x+int(y) for x,y in zip(count,flags)]
    print(p.parent.name,p.name,rows[0]['sha'],len(rows),*count,sep='\t')
print('run','arm','sha','N','fullPrompt','calcInQuery','plannerAdapter','urlUpdate','eligibleRequest','eligibleResponse',sep='\t')
for path in sys.argv[1:]:inspect(Path(path))
