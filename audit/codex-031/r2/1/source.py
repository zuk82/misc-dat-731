"""Run at Git root. Reports provenance for production, tests and supporting checker."""
from pathlib import Path
import subprocess,hashlib
base='a5a945de8c9d88d0a9bc6b06c655b85309128d1a'
def git(*args):return subprocess.check_output(['git',*args]).decode().strip()
dest=Path(__file__).resolve().parent
labels={'8b78832':'F01 F02 F05','0ed00f9':'AC04','90af751':'AC05 AC08','62d285c':'F03','1c8e9e5':'AC06','43ec81b':'AC07 AC08','35ba9b6':'AC09','29c9554':'F01 F02 F05','3624840':'AC04 AC05 AC08','e6d10ec':'AC05 AC06 AC08','057a52e':'AC07 I31'}
prod=git('log','-1','--format=%H','--','app/src/main')
test=git('log','-1','--format=%H','--','app/src/test')
records=['kind\tpath\tadded\tdeleted\tgit_before\tgit_after\tsha256\tcommits\tcriteria']
for line in git('diff','--numstat',base,'HEAD','--','app/src/main','app/src/test','tools/ci-summary.py').splitlines():
 add,sub,path=line.split('\t')
 kind='production' if path.startswith('app/src/main/') else 'test' if path.startswith('app/') else 'checker'
 revs=git('log','--reverse','--format=%H',base+'..HEAD','--',path).splitlines()
 old=git('ls-tree',base,'--',path)
 prev=old.split()[2] if old else '-'
 current=git('rev-parse','HEAD:'+path)
 checksum=hashlib.sha256(Path(path).read_bytes()).hexdigest()
 ids=' '.join(dict.fromkeys(word for rev in revs for word in labels.get(rev[:7],'I31').split()))
 records.append('\t'.join([kind,path,add,sub,prev,current,checksum,','.join(revs),ids]))
print('\n'.join(records))
