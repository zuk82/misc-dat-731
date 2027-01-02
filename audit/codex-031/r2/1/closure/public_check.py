"""Read a published engineering prerelease and re-fetch its assets without credentials."""
from pathlib import Path
import hashlib,json,subprocess,sys
repo='zuk82/misc-dat-731'
sha,source,dest=sys.argv[1:]
tag='asu-wo031-r21-closure-cp70-'+sha[:7]
base='https://github.com/'+repo
d=Path(dest)
d.mkdir(parents=True,exist_ok=True)
def run(*args):
    return subprocess.check_output(args).decode()
ref=run('git','ls-remote','origin','refs/tags/'+tag).split()[0]
assert ref==sha
info=json.loads(run('gh','api',f'repos/{repo}/releases/tags/{tag}'))
assert info['prerelease'] and not info['draft'] and info['tag_name']==tag and info['target_commitish']==sha
assets=info['assets']
assert len(assets)==7 and {a['name'] for a in assets}=={p.name for p in Path(source).iterdir()}
print('Release',info['id'],tag,sha,info['html_url'],sep='\t')
for a in assets:
    name=a['name']
    assert name.startswith('ASU-WO031-R2-1-CLOSURE-') and Path(name).name==name
    url=a['browser_download_url']
    assert url==base+'/releases/download/'+tag+'/'+name
    subprocess.run(['curl','-q','--fail','--silent','--show-error','--location','--proto','=https','--proto-redir','=https','--max-time','90','--output',str(d/name),url],check=True)
    data=(d/name).read_bytes()
    digest='sha256:'+hashlib.sha256(data).hexdigest()
    assert len(data)==a['size'] and data==(Path(source)/name).read_bytes()
    assert not a.get('digest') or a['digest']==digest
    print(name,a['id'],len(data),digest,url,sep='\t')
