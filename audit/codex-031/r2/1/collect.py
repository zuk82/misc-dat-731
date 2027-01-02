"""Reduce the open CP47 fixtures. Only use the synthetic transport, never real traffic."""
from pathlib import Path
import sys, json, collections, hashlib, urllib.parse
d=Path(sys.argv[1])
sha=lambda b:hashlib.sha256(b).hexdigest()
def packet(e):
 if e[1]=='post':
  host,size,digest,text=e[5:]
  assert len(text.encode())==size and sha(text.encode())==digest
  obj=json.loads(text)
  if 'messages' in obj:
   system=[m['content'] for m in obj['messages'] if m['role']=='system']
   content=[m['content'] for m in obj['messages'] if m['role']!='system']
  else:
   system=[q['text'] for q in obj.get('systemInstruction',{}).get('parts',[])]
   content=[q['text'] for msg in obj['contents'] for q in msg['parts']]
  kind='serialized'
 else:
  host,user,sysmsg=e[5:]
  text=user+'\n'+sysmsg
  content=[user];system=[sysmsg]
  size=len(user.encode())+len(sysmsg.encode());digest=sha(text.encode());kind='double'
 return dict(kind=kind,host=host,bytes=size,sha=digest,prompt=content,
    system=[sha(m.encode()) for m in system],markers=[m for m in markers if m in text])
markers='38412 38418 68491 68498 73654 73662 832741 832725 Sawo314 Tunas684 Flora928 83951'.split()
for group in sys.argv[2:] or ('b','post','web','urlcontrol','extra'):
 log=(d/(group+'.out')).read_text().splitlines()
 assert 'STATUS bank 1 0 0' in log
 trial=Path(log[0]); cases=[json.loads(s)['id'] for s in (trial/'cases').read_text().splitlines()]
 rows=list(map(json.loads,(trial/'results').open()))
 assert cases==[x['id'] for x in rows] and len(set(cases))==len(cases)
 for x in rows:
  ev=sorted(x['events'],key=lambda a:a[0])
  def events(*k):return [e for e in ev if e[1] in k]
  ticks=events('turn','click')
  start=ticks[0][0]
  out=[(e[0],e[5]) for e in events('chat','update') if e[5]]
  if events('list'):
   displayed=events('list')[-1]
   out=[(displayed[0],t) for t in displayed[5][1:]]
  sql=[e for e in events('sql') if e[2] in ['send','click']]
  io=[e for e in events('io') if e[2]=='send']
  end=events('settled','list')[-1][0]
  calls=list(map(packet,events('post','model')))
  values=[t for _,t in out]
  result=dict(group=group,id=x['id'],messages=values,packets=calls,queries=[e[5] for e in events('web')],
     urls=[urllib.parse.unquote_plus(e[5]) for e in events('url')],adapter=[e[6] for e in events('adapter')],
     effect=len(events('effect')),tts=len(events('tts')),tasks=x['tasks'],history=len(x['history']),
     localStore=[row[2] for row in x['history'] if 'Sawo314' in row[1]],
     observations=[[e[1],*e[5:]] for e in events('withdraw','readback','rotated')],
     first_us=out[0][0]-start if out else None, final_us=end-start,
     sql=len(sql),mainSql=sum(e[3] for e in sql),writes=sum(e[5]!='SELECT' for e in sql),
     fileOps=len(io) if group=='extra' else None,mainFiles=sum(e[3] for e in io) if group=='extra' else None)
  print(json.dumps(result,ensure_ascii=False,separators=(',',':')))
