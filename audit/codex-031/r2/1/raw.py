"""Retain only public synthetic request JSON, no environment, header, key or response."""
import hashlib,json,sys
from pathlib import Path
def bodies(folder):
 out={}
 for group in ['post','web','urlcontrol']:
  trial=Path((folder/(group+'.out')).read_text().splitlines()[0])
  for x in map(json.loads,(trial/'results').read_text().splitlines()):
   for ev in x['events']:
    if ev[1]!='post': continue
    h,n,key,s=ev[5:]
    assert len(s.encode())==n and hashlib.sha256(s.encode()).hexdigest()==key
    assert set(json.loads(s)) in ({'generationConfig','contents','systemInstruction'},{'model','messages','response_format','temperature','stream'})
    out[key]=s
 return out
if __name__=='__main__':
 print(json.dumps(bodies(Path(sys.argv[1])),sort_keys=True,ensure_ascii=False,indent=1))
