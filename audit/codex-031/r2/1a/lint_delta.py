from pathlib import Path
from collections import Counter
import subprocess
d=Path(__file__).resolve().parent
base='96ef1bf413cfea779e490b069dab9a8a64804d50'
def rows(p):return Counter(p.read_text().splitlines())
local=rows(d.parent/'1/closure/lint69.tsv')
ci=rows(d/'lint96.tsv')
assert not local-ci and sum((ci-local).values())==11 and sum(local.values())==268
print('rule\tseverity\tfile\tline\tdependency')
for row in sorted((ci-local).elements()):
    rule,level,path,n=row.split('\t')
    assert rule=='GradleDependency' and path=='app/build.gradle.kts'
    line=subprocess.check_output(['git','show',base+':'+path],text=True).splitlines()[int(n)-1]
    print(row,line.split('"')[1].replace('$roomVersion','2.6.1'),sep='\t')
