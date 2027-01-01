from pathlib import Path
import subprocess as sp,hashlib,csv,json
D=Path(__file__).resolve().parent
v='8b72ed76ea240097a51c537e1afcf6f94040f910'
c='526883c0a3ce4442e86a57b46a0292055b7c8d53'
def git(*args):return sp.check_output(['git',*args]).decode().strip()
assert not git('diff','--name-only',v,c,'--','.',':(exclude)audit')
git('merge-base','--is-ancestor',v,c)
git('merge-base','--is-ancestor','ff72f5430b54ae04cef0d6751fea69ad28ed83d6',v)
f=Path('audit/codex-031/r1/t1/final')
h=lambda p:hashlib.sha256(p.read_bytes()).hexdigest()
rows=list(csv.DictReader((f/'EVIDENCE_INDEX.tsv').open(),delimiter='\t'))
assert len(rows)==290 and all(h(f/r['path'])==r['sha256'] for r in rows)
assert h(D/'legacy.tsv')==h(f/'ACCEPTANCE_MATRIX.tsv') and h(D/'suites.json')==h(f/'ci/89-summary.json')
s=[i for a in json.loads((D/'suites.json').read_text()).values() for i in a]
assert len(s)==324 and sum(i['tests'] for i in s)==3172 and not any(i[k] for i in s for k in ('errors','failures','skipped'))
print('item\tnilai')
for x in [v,c]:
 print(x,git('rev-parse',x+'^{tree}'),sep='\t')
for p in ['app','app/src/main','app/src/androidTest','app/src/test','app/src/sharedTest','.github/workflows/android-build.yml','gradle/wrapper/gradle-wrapper.jar']:
 print(p,git('rev-parse',v+':'+p),sep='\t')
for p in [f/'EVIDENCE_INDEX.tsv',f/'ci/89-summary.json',f/'ci/89-lint.tsv',f/'ACCEPTANCE_MATRIX.tsv',Path('build.gradle.kts')]:print(p,h(p),sep='\t')
print('JDK/Gradle/AGP/Kotlin/KSP/SDK\tTemurin17.0.19/8.7/8.5.2/1.9.24/1.9.24-1.0.20/34\nCI89.2\t2879+293=3172, 324 suite, tanpa ID metode\n014-E expected only\td6219fe829bf19b503770e6b27f904535687c91055402c7e44692b06057a1c47')
