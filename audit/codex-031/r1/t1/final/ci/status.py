"""Store only public identifiers, step outcomes, hosted runner label and archive metadata."""
import subprocess,json,sys
from pathlib import Path
assert __debug__
def api(s):
    return json.loads(subprocess.check_output(['gh','api','repos/zuk82/misc-dat-731/actions/runs/'+str(run)+s]))
def keep(r,keys):return {k:r[k] for k in keys.split()}
ci=Path(__file__).resolve().parent
n=sys.argv[1]
run,number,attempt,sha,branch,*_= (ci/(n+'.tsv')).read_text().splitlines()[0].split('\t')
r=api('')
meta=keep(r,'id run_number run_attempt head_sha head_branch status event conclusion created_at updated_at path html_url')
assert int(number)==r['run_number'] and int(attempt)==r['run_attempt'] and r['head_sha']==sha
assert branch==r['head_branch']=='codex/asu-takeover-001' and r['event']=='workflow_dispatch'
assert r['status']=='completed',r['status']
meta['jobs']=[]
for j in api('/attempts/'+attempt+'/jobs')['jobs']:
    assert j['head_sha']==sha
    row=keep(j,'id name status conclusion started_at completed_at labels')
    row['steps']=[keep(s,'name conclusion') for s in j['steps'] or []]
    meta['jobs'].append(row)
meta['artifacts']=[keep(x,'id name digest size_in_bytes created_at expires_at') for x in api('/artifacts')['artifacts']]
print(json.dumps(meta,indent=2))
