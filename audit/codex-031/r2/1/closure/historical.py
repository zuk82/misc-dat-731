"""Replay all CP59 mutations, substituting the strengthened R3 module in memory."""
import sys,tempfile,subprocess
from pathlib import Path
root=Path(__file__).resolve()
with tempfile.TemporaryDirectory() as tmp:
    path='audit/codex-031/r2/1'
    data=subprocess.check_output(['git','archive','a347e25f32d6a17b643895ec507290a81b6e79d3',path],cwd=root.parents[5])
    subprocess.run(['tar','xf','-','-C',tmp],input=data,check=True)
    sys.path.insert(0,str(Path(tmp)/path))
    import verify,mutations
    assert verify.D.resolve()==Path(tmp)/path
    import r3
    verify.r3=r3
    mutations.exercise()
