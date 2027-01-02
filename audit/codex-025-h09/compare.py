"""Small synthetic controls against the exact script and lifecycle readers."""
import base64
import os
import pathlib
import re
import subprocess
import tempfile

def source(ref, file):
    return subprocess.check_output(['git','show',f'{ref}:{file}'],text=True)

for ref in ['303a7f6','1e2fa9c']:
    code=source(ref,'app/src/main/kotlin/com/example/asu/termux/TermuxBridge.kt')
    template = re.search(r'return "(echo \$encodedScript .*)"',code).group(1)
    template = template.replace(r'\$', '$').replace(r'\"','"').replace('$scriptName','fixture.sh')
    for kind, body in [('middle',b'true\nfalse\ntrue'),('pipeline',b'false | true\ntrue')]:
        with tempfile.TemporaryDirectory() as d:
            command=template.replace('$encodedScript',base64.b64encode(body).decode())
            result=subprocess.run(['bash','-c',command],env=dict(os.environ,HOME=d),cwd=d,timeout=4,capture_output=True)
            assert result.returncode == (0 if ref=='303a7f6' else 1)
            assert not list(pathlib.Path(d).iterdir())
            print(ref,kind,'exit',result.returncode)
    parser=source(ref,'tools/terminal-events.py')
    for data in ['I/am_proc_died(  812): [0,1200,com.termux,0,2]', '', 'I/am_crash( 812): [broken]']:
        print(ref,subprocess.check_output(['python3','-c',parser],text=True,input=data).strip())
