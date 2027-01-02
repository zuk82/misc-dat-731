"""Run inside a disposable copy. Rebuild both manifests before each semantic test."""
from pathlib import Path
import shutil,sys,tempfile,subprocess,os
def exercise():
 from verify import D,P,content,checksums,evidence,sha,json
 def reindex():
  def allfiles():
   return sorted(p for p in D.rglob('*') if p.is_file() and p.name!='SHA256SUMS.txt')
  (D/'EVIDENCE_INDEX.tsv').write_text(''.join(f'{p.relative_to(D)}\t{p.stat().st_size}\n' for p in allfiles() if p.name!='EVIDENCE_INDEX.tsv'))
  (D/'SHA256SUMS.txt').write_text(''.join(f'{sha(p.read_bytes())}  ./{p.relative_to(D)}\n' for p in allfiles()))
  checksums()
 cases=[]
 def test(k,path,data):
  p=D/path
  orig=p.read_text()
  assert data!=orig,k
  try:
   p.write_text(data)
   reindex()
   try:evidence()
   except (AssertionError,KeyError,ValueError,IndexError): cases.append(k)
   else:raise RuntimeError('Mutasi diterima '+k)
  finally:p.write_text(orig)
 def line(k,path,id,mut):
  raw=content(path).splitlines(keepends=True)
  for i,s in enumerate(raw):
   x=json.loads(s)
   if x.get('id')==id:
    mut(x)
    raw[i]=json.dumps(x,ensure_ascii=False)+'\n'
    test(k,path,''.join(raw));return
  raise ValueError(k)
 def sub(k,path,old,new):test(k,path,content(path).replace(old,new,1))
 reindex();evidence()
 for key,field,value in [('SQL','mainSql',1),('I/O','mainFiles',1),('aksi','effect',1),('TTS','tts',1)]:
  line(key,'wire57.jsonl','N3',lambda x:x.update({field:value}))
 for name,fn in [('marker',lambda x:x['packets'][0].update(markers=['38412'])),
    ('tujuan',lambda x:x['packets'][0].update(host='wrong.invalid')),
    ('ketiga',lambda x:x['packets'].append(x['packets'][0])),
    ('sistem',lambda x:x['packets'][0].update(system=['dynamic']))]:
  line(name,'wire57.jsonl','click-R01-activity',fn)
 line('kueri','wire57.jsonl','click-backup-fragment',lambda x:x['urls'].append(x['urls'][0]))
 line('duplikat','wire57.jsonl','N2',lambda x:x['messages'].append('= 45'))
 sub('body','public-bodies.json','Cari peta bakau','Cari 38412')
 sub('clip','recheck57.txt','switched clip=false','switched clip=true')
 sub('revoke','network.txt','revoke calls=G ','revoke calls=G,Q ')
 sub('STOP','network.txt','stop calls=G ','stop calls=G,Q ')
 sub('alat','recheck57.txt','OFF=MODE_OFF','OFF=ALLOW')
 sub('take terlambat','take.tsv','1500000000\t2\t0','1500000000\t2\t1')
 sub('tiga arm','schedules57.tsv','twice\tA/CHAT\t2','twice\tA/CHAT\t3')
 sub('ACK','schedules57.tsv','H1\tA/CHAT\t2\t1\ttrue','H1\tA/CHAT\t2\t1\tfalse')
 rows=content('dl57.jsonl').splitlines()
 x=json.loads(rows[0])
 start=next(e[0]for e in x['trace']if e[1]=='t0')
 take=next(e for e in x['trace']if e[1]=='take' and e[2]!='-')
 take[0]=start+1500000000
 rows[0]=json.dumps(x)
 test('DL02','dl57.jsonl','\n'.join(rows)+'\n')
 for i,event,v in [('A1','returned','false'),('C0','priority','READY/48'),('D1','take','empty'),('D0','history',''),('C1','take','bad'),('B1','take','bad')]:
  line(i+event,'r3.jsonl',i,lambda x:next(e for e in x['trace']if e['k']==event).update(v=v))
 line('model ganda','r3.jsonl','A0',lambda x:x.update(model=2))
 test('identitas','R21-tests.tsv',''.join(content('R21-tests.tsv').splitlines(True)[1:]))
 sub('skip','ci92-summary.json','"skipped": 0','"skipped": 1')
 sub('kuota','CI_LEDGER.tsv','failure\t3\t0','failure\t3\t1')
 sub('status','STATUS.tsv','I32\tFAIL','I32\tPASS')
 sub('hasil','open.tsv','P1b\torder','P1b\tok')
 sub('rollback','rollback.tsv','5dc38a3b4383','0dc38a3b4383')
 reindex();evidence()
 print('Ditolak sesudah hash dihitung ulang',len(cases))
 print(', '.join(cases))
if __name__=='__main__':
 if not __debug__:raise RuntimeError('Aktifkan assertion')
 if sys.argv[1:]==['--isolated'] and Path(os.environ.get('R21_TEMP_TEST','')).resolve()==Path(__file__).parent.resolve() and 'R21_TEMP_TEST'in os.environ:exercise()
 else:
  with tempfile.TemporaryDirectory() as tmp:
   dest=Path(tmp)/'proof'
   shutil.copytree(Path(__file__).resolve().parent,dest,ignore=shutil.ignore_patterns('__pycache__'))
   subprocess.run([sys.executable,'-B',str(dest/'mutations.py'),'--isolated'],check=True,env=dict(os.environ,R21_TEMP_TEST=str(dest)))
