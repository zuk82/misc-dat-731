"""Process accounting for an already compiled Robolectric driver, on Linux."""
import json,os,resource,subprocess,sys,time
from pathlib import Path
d=Path(os.environ['RUNNER_TEMP'])
trial=Path((d/'extra.out').read_text().splitlines()[0])
suffix="_"+sys.argv[1] if len(sys.argv)>1 else ""
assert suffix in ("","_2","_3")
cp=(trial/'d1-classpath').read_text().strip()
env=dict(os.environ,R1_CASES=str(trial/'cases'),R1_OUT=str(trial/('repeat'+suffix)),RUNNER_TEMP=str(trial),
         R1_SHA=subprocess.check_output(['git','log','-1','--format=%H','--','app/src/main'],text=True).strip())
assert not (trial/('repeat'+suffix)).exists()
with (trial/('repeat'+suffix+'.log')).open('w') as f:
 start=time.monotonic_ns()
 subprocess.run(['java','-ea','-Xmx2g','-Drobolectric.dependency.dir='+str(trial/'sdk'),'-cp',str(trial/'probe')+':'+cp,'RunR4','Probe31','bank'],cwd='app',env=env,check=True,stdout=f,stderr=f)
 elapsed=time.monotonic_ns()-start
r=resource.getrusage(resource.RUSAGE_CHILDREN)
assert 'STATUS bank 1 0 0' in (trial/('repeat'+suffix+'.log')).read_text()
cases=[json.loads(x)['id'] for x in (trial/('repeat'+suffix)).read_text().splitlines()]
assert len(cases)==62 and cases==[json.loads(x)['id'] for x in (trial/'cases').read_text().splitlines()]
print(json.dumps(dict(production=env['R1_SHA'],n=len(cases),elapsed_ns=elapsed,cpu_user_s=r.ru_utime,cpu_sys_s=r.ru_stime,peak_RSS_KiB=r.ru_maxrss)))
