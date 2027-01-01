import json,sys
from pathlib import Path
w=Path(sys.argv[1])
for x in map(json.loads,(w/'results').open()):
 events=[]
 for t,k,phase,main,tid,*a in x['events']:
  if k in ['url','committed','view','lost','cut','fixture','ready','web','effect','click','settled','interrupted']: pass
  elif k=='row':a=a[:8]
  elif k=='post':
   obj=json.loads(a[3]);sysmsg=str(obj.get('systemInstruction',obj.get('system_instruction','')))+str([z for z in obj.get('messages',[]) if z['role']=='system'])
   a=a[:3]+['38412' in a[3],'38412' in sysmsg,'38418' in a[3],'68491' in a[3],'68491' in sysmsg,'73654' in a[3],'Tunas684' in a[3]]
  elif k in ['list','model','chat','update','tts','adapter','user']:
   a=[m for m in ['832741','832725','Tunas684','38412','38418','kenari','peta bakau','bunga kapas','https://','71','Kompas'] if m in str(a)]
  else:continue
  events.append([t,k,phase,main,*a])
 proof=w/x['id'].split('-')[-1]/'proof'
 print(json.dumps(dict(id=x['id'],pid=x['pid'],first=proof.read_text() if proof.exists() else None,events=events,history=len(x['history'])),separators=(',',':')))
