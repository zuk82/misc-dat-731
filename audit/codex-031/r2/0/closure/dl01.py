"""Isolated replay using exact CP41 files. No modification of verifier or trusted Git."""
import hashlib,json,pathlib,subprocess,sys,tempfile,shutil
D=pathlib.Path(__file__).resolve().parents[1]
def sha(p):return hashlib.sha256(p.read_bytes()).hexdigest()
with tempfile.TemporaryDirectory(dir=pathlib.Path.cwd().parent) as w:
 w=pathlib.Path(w)
 for row in (D/'closure/cp41/SHA256SUMS.txt').read_text().splitlines():
  h,n=row.split('  ')
  p=D/'closure/cp41'/n
  if not p.exists():p=D/n
  assert sha(p)==h,n
  (w/n).parent.mkdir(exist_ok=True,parents=True)
  shutil.copyfile(p,w/n)
 shutil.copyfile(D/'closure/cp41/SHA256SUMS.txt',w/'SHA256SUMS.txt')
 def check():
  subprocess.run(['sha256sum','--quiet','-c','SHA256SUMS.txt'],cwd=w,check=True)
  cp=subprocess.run([sys.executable,'-B','verify.py'],cwd=w,capture_output=True,text=True)
  print('exit',cp.returncode,cp.stdout.strip(),cp.stderr.strip())
  cp.check_returncode()
 p=w/'race.jsonl'
 print('CP41 verify.py',sha(w/'verify.py'),'race',sha(p))
 check()
 rows=p.read_bytes().splitlines(True)
 for i,b in enumerate(rows):
  r=json.loads(b)
  if r['case']=='fullRace':
   print('remove',[e for e in r['trace'] if e[1]=='ack'])
   r['trace']=[e for e in r['trace'] if e[1]!='ack']
   rows[i]=(json.dumps(r,separators=(',',':'))+'\n').encode()
 p.write_bytes(b''.join(rows))
 idx=w/'EVIDENCE_INDEX.tsv'
 idx.write_text(''.join(('race.jsonl\t%d\t%s\t'%(p.stat().st_size,sha(p))+row.split('\t',3)[3]) if row.startswith('race.jsonl\t') else row for row in idx.read_text().splitlines(True)))
 f=w/'SHA256SUMS.txt'
 f.write_text(''.join(sha(w/n)+'  '+n+'\n' for _,n in [l.split('  ') for l in f.read_text().splitlines()]))
 print('mutated race',sha(p),'index',sha(idx),'manifest',sha(f))
 check()
