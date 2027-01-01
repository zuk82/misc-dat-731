"""Refresh local manifest and index only. Never rewrites trusted pins."""
from pathlib import Path
import hashlib
D=Path(__file__).resolve().parents[1]
def index(d):
 def digest(p):return hashlib.sha256(p.read_bytes()).hexdigest()
 names=sorted(p.relative_to(d).as_posix() for p in d.rglob('*') if p.is_file() and '__pycache__' not in p.parts and p!=d/'SHA256SUMS.txt')
 f='EVIDENCE_INDEX.tsv'
 prior=dict((r.split('\t')[0],r.split('\t')[-1]) for r in (d/f).read_text().splitlines()[1:])
 (d/f).write_text('path\tbytes\tsha256\tacuan\n'+''.join('%s\t%d\t%s\t%s\n'%(n,(d/n).stat().st_size,digest(d/n),prior.get(n,'CP41 + ASU-031-R2-0-CLOSURE-CP41')) for n in names if n!=f))
 (d/'SHA256SUMS.txt').write_text(''.join(digest(d/n)+'  ./'+n+'\n' for n in names))
if __name__=='__main__':index(D)
