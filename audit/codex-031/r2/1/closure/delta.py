"""Join CP47 frozen locations to changed production files. Not a runtime verdict."""
import csv, subprocess
from pathlib import Path
def files(a,b):
    return set(subprocess.check_output(['git','diff','--name-only',a,b,'--','app/src/main'],text=True,cwd=Path(__file__).resolve().parents[5]).splitlines())
old=files('a5a945d','a347e25')
new=files('a347e25','HEAD')
print('set','id','source','cp48_59','closure','status',sep='\t')
for suffix,count in [('AUTHORITY-MATRIX-FINAL',651),('CALLBACK-RESOLUTION',268)]:
    data=list(csv.DictReader(open('../../0/ASU-WO031-R2-0-'+suffix+'.tsv'),delimiter='\t',quoting=csv.QUOTE_NONE))
    assert len(data)==count
    for r in data:
        p=r['location'].split(':')[0]
        print(suffix,r.get('ID',r.get('event')),p,int(p in old),int(p in new),'NOT_VERIFIED',sep='\t')
