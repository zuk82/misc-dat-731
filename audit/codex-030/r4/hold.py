"""Generate the emergency diagnostics in a separate clean checkout only."""
import hashlib,sys,subprocess
from pathlib import Path
root=Path.cwd().resolve()
assert root==Path(sys.argv[1]).resolve() and root!=Path(__file__).resolve().parents[3]
assert not subprocess.check_output(['git','status','--porcelain'])
assert subprocess.check_output(['git','rev-parse','HEAD'],text=True).strip()==sys.argv[2]
subprocess.run(['git','apply','audit/codex-030/r3/hold.patch'],check=True)
main=Path('app/src/main/kotlin/com/example/asu/chat/AsuChatOrchestrator.kt')
assert main.read_text().count('deliverSearch(')==1 and main.read_text().count('Unit // Emergency hold.')==3
src=Path('app/src/test/kotlin/com/example/asu/chat/Outer30Test.kt')
out=src.with_name('HoldOuterTest.kt')
code=src.read_text().split('    @Test fun voice()')[0].replace('class Outer30Test','class HoldOuterTest')
assert '@Test' not in code
code+=''.join(f'    @Test fun hold{x}()=runCase("hold{x}","000")\n' for x in ['Full','Stale','Partial','Voice'])
out.write_text(code+'}\n')
for path in (main,out):
    print(hashlib.sha256(path.read_bytes()).hexdigest(),path)
