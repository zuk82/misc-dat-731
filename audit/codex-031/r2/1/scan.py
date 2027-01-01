"""Fail on secret formats or private archives. Do not print matching contents."""
from pathlib import Path
import sys,re
def scan(files):
 count=0
 for name,b in files:
  path=Path(name)
  if path.name in ['.env','local.properties','google-services.json'] or path.suffix.lower() in ['.key','.pem','.jks','.p12','.keystore'] or '..' in path.parts or path.is_absolute():raise ValueError(name)
  if re.search(rb'-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----|\b(?:github_pat_[\w]{50,}|gh[pousr]_[A-Za-z0-9]{32,}|AIza[A-Za-z0-9_-]{35}|sk-[\w-]{40,}|AKIA[0-9A-Z]{16})\b|[?&]X-Amz-Signature=[a-f0-9]{64}',b): raise ValueError(name)
  count+=1
 return count
if __name__=='__main__':
 root=Path(__file__).resolve().parent
 print('Berkas audit dipindai',scan((str(f.relative_to(root)),f.read_bytes()) for f in root.rglob('*') if f.is_file()))
