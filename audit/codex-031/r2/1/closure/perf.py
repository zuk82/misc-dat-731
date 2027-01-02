"""Run after paired.sh prepared each isolated classpath. No compiler during samples."""
from pathlib import Path
import json,sys,subprocess,os,resource,time
roots=dict(zip(('V4','CP59','Closure'),map(Path,sys.argv[1:])))
assert len(roots)==3
def batch(name,number):
    root=roots[name]
    trial=Path((root/'extra.out').read_text().splitlines()[0])
    cp=(trial/'d1-classpath').read_text().strip()
    repo=Path(next(p for p in cp.split(':') if 'runtime_app_classes_jar' in p)).parents
    app=next(p for p in repo if p.name=='app')
    sha=subprocess.check_output(['git','log','-1','--format=%H','--','src/main'],cwd=app,text=True).strip()
    cases=trial/'perf_cases'
    outputs=trial/f'sample{number}'
    assert not outputs.exists()
    tasks=list(map(json.loads,(trial/'cases').read_text().splitlines()[:2]))
    assert len(tasks)==2
    cases.write_text(''.join(json.dumps(dict(t,id=t['id'][:-2]+str(i)))+'\n' for i in range(37) for t in tasks))
    env=dict(os.environ,R1_CASES=str(cases),R1_OUT=str(outputs),RUNNER_TEMP=str(trial),R1_SHA=sha)
    with (trial/f'batch{number}.log').open('w') as log:
        p=subprocess.Popen(['java','-ea','-Xmx2g','-Drobolectric.dependency.dir='+str(trial/'sdk'),'-cp',str(trial/'probe')+':'+cp,'RunR4','Probe31','bank'],cwd=app,env=env,stdout=log,stderr=log)
        _,status,r=os.wait4(p.pid,0)
        p.returncode=os.waitstatus_to_exitcode(status)
        assert p.returncode==0
    rows=list(map(json.loads,outputs.read_text().splitlines()))
    assert len(rows)==74
    for x in rows:
        events=sorted(x['events'],key=lambda a:a[0])
        def ev(*k):return [e for e in events if e[1] in k]
        sql=[e for e in ev('sql') if e[2] in ('send','click')]
        io=[e for e in ev('io') if e[2]=='send']
        model=ev('model')
        print(json.dumps(dict(arm=name,sha=sha,batch=number,id=x['id'],cpu=r.ru_utime+r.ru_stime,rss=r.ru_maxrss,
             us=ev('settled','list')[-1][0]-ev('turn','click')[0][0],sql=len(sql),io=len(io),main=sum(e[3] for e in sql+io),
             model=len(model),web=len(ev('web')),http=len(ev('url')),size=sum(len(e[6].encode())+len(e[7].encode()) for e in model),
             calc=any('832725' in e[5] for e in ev('chat','update')),link=any('https://' in e[5] for e in ev('chat','update')))),flush=True)
for n in range(3):
    names=list(roots)
    for name in names[n:]+names[:n]:
        batch(name,n)
