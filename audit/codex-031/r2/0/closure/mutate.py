"""Independent copies, genuine re-index and local rehash before calling production verifier core."""
from semantic import *
from index import index
import tempfile,shutil
OUT=P+'SEMANTIC-MUTATIONS.tsv'
def check_hash(d):
 manifest={s[2:]:h for h,s in [l.split('  ',1) for l in (d/'SHA256SUMS.txt').read_text().splitlines()]}
 files={p.relative_to(d).as_posix():p for p in d.rglob('*') if p.is_file() and p!=d/'SHA256SUMS.txt' and '__pycache__' not in p.parts}
 ok({n:hashlib.sha256(p.read_bytes()).hexdigest() for n,p in files.items()}==manifest,'local.sha')
 ok({n:(int(size),h) for n,size,h,_ in tsv(d,'EVIDENCE_INDEX.tsv')}=={n:(p.stat().st_size,manifest[n]) for n,p in files.items() if n!='EVIDENCE_INDEX.tsv'},'local.index')
def change(d,i):
 file='race.jsonl' if i<=8 or i==21 else RUN
 if i in [15,16,17,18,19,20,27,28]:
  file,before,after={
   15:(PART,'1684517556','1500000'),16:('H.tsv','failed\tA/CHAT\t1\t0\tfalse','failed\tA/CHAT\t1\t0\ttrue'),
   17:(SUMMARY,'\t38412\n','\t-\n'),18:(SUMMARY,'click-R01-activity\t2','click-R01-activity\t1'),
   19:('closure/controls.tsv','failed\tJVM\t0\tpositive send\tfalse\ttrue\tFAIL','failed\tJVM\t0\tpositive send\tfalse\ttrue\tPASS'),
   20:(P+'ACCEPTANCE.tsv','B14\tPARTIAL','B14\tPASS'),
   27:(SUMMARY,'G,Q,Q2,G2','G,Q'),28:(P+'REPRODUCTION.tsv','mengandung 38412','tanpa penanda')}[i]
  if i==15:
   x=tsv(d,PART)[4];before=x[19];after=str(int(x[14])-int(x[11]))
  s=(d/file).read_text();ok(before in s,'mutation.target')
  (d/file).write_text(s.replace(before,after,1))
 else:
  p=d/file;raw=p.read_bytes().splitlines(True);ix=0 if file!=RUN else 3
  r=json.loads(raw[ix]);t=r['trace']
  def get(k,n=0):return [e for e in t if e[1]==k][n]
  def remove(k,n=0):t.remove(get(k,n))
  if i==1:t[:]=[e for e in t if e[1]!='ack']
  elif i in (2,3):remove('ack',i-2)
  elif i==4:get('ack')[2],get('ack',1)[2]=True,False
  elif i==5:get('ack',1)[0]=get('take',1)[0]-1
  elif i==6:t.insert(t.index(get('ack',1)),get('take',1).copy())
  elif i==7:remove('offer',1)
  elif i==8:t.insert(t.index(get('take',1)),get('offer',1).copy())
  elif i==9:get('take',1)[2]='other-result'
  elif i==10:get('offer')[2]=('B' if get('owner')[2]=='A' else 'A')+'/chat'
  elif i==11:get('offer')[2]=get('owner')[2]+'/voice'
  elif i==12:r['version']=2
  elif i==13:get('dispatcher')[0]=get('blocked')[0]-1
  elif i==14:get('t0')[0]=get('dispatcher')[0]
  elif i==21:remove('cas')
  elif i==22:get('attempt',1)[2]=get('attempt')[2]
  elif i==23:remove('released')
  elif i==24:t.remove(next(e for e in t if e[1]=='end' and e[2]=='1/true'))
  elif i==25:remove('return')
  elif i==26:remove('claim')
  elif i==29:get('beforeCas')[2]=get('beforeCas')[2]+'9'
  elif i==30:r['counts']='201'
  elif i==31:get('blocked')[2]='other'
  elif i==32:remove('dispatcher')
  elif i==33:get('attempt')[2]=get('attempt')[2].replace('r4-a','r4-b')
  elif i==34:remove('take')
  elif i==35:remove('ack',1)
  elif i==36:
   z=get('initial');y=get('initial',1)
   # independent read completion order, preserve per-worker barrier
   z[2:],y[2:]=y[2:],z[2:]
  raw[ix]=(json.dumps(r,separators=(',',':'))+'\n').encode()
  p.write_bytes(b''.join(raw))
 return file
def run():
 labels='all_ACK negative_ACK positive_ACK swap_ACK early_ACK double_take no_offer third_offer result receiver channel version causal_clock shifted_t0 omit_dispatcher false_success private_summary HTTP_count failed_positive acceptance CAS attempt release outer_end return claim provider_count privacy_report stale_snapshot counts wrong_worker dispatcher task missing_take partial_ACK'.split()
 out=[]
 for i,lab in enumerate(labels+['parallel'],1):
  with tempfile.TemporaryDirectory() as tmp:
   d=Path(tmp)/'copy'
   shutil.copytree(D,d,ignore=shutil.ignore_patterns('__pycache__'))
   file=change(d,i)
   ok((D/file).read_bytes()!=(d/file).read_bytes(),'unchanged')
   index(d);check_hash(d)
   try:validate(d)
   except ValueError as err:
    why=str(err)
    ok(i!=36 and why.split('.')[0] in {'ack','causal','take','offer','result','recipient','cross','replay','historical','cas','attempt','single','tx','snapshot','final','worker'},'unexpected '+why)
   else:
    ok(i==36,'mutation accepted '+lab)
    continue
   layer='rekonsiliasi' if why.startswith(('cross','replay','historical')) else 'struktur' if why.startswith('single.') else 'semantik'
   out.append([i,lab,file,'OK','DIFF','DIFF',layer,why,'REJECT'])
 return render('id family file local_rehash snapshot_diff Git_blob_if_compared layer reason result',out)
if __name__=='__main__':
 result=run()
 if '--write' in sys.argv:(D/OUT).write_text(result)
 ok(result==(D/OUT).read_text(),'mutation.report')
 print('Negative rejected',len(result.splitlines())-1,'independent order accepted 1')
