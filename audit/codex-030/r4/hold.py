"""Generate the emergency diagnostics in a separate clean checkout only."""
import hashlib,sys,subprocess
from pathlib import Path
root=Path.cwd().resolve()
assert root==Path(sys.argv[1]).resolve() and root!=Path(__file__).resolve().parents[3]
assert not subprocess.check_output(['git','status','--porcelain'])
assert subprocess.check_output(['git','rev-parse','HEAD'],text=True).strip()==sys.argv[2]
subprocess.run(['git','apply',str(Path(__file__).resolve().with_name('hold.patch'))],check=True)
main=Path('app/src/main/kotlin/com/example/asu/chat/AsuChatOrchestrator.kt')
assert main.read_text().count('deliverSearch(')==1 and main.read_text().count('// Emergency hold.')==3
src=Path('app/src/test/kotlin/com/example/asu/chat/Outer30Test.kt')
out=src.with_name('HoldOuterTest.kt')
code=src.read_text().split('    @Test fun voice()')[0].replace('class Outer30Test','class HoldOuterTest')
assert '@Test' not in code
code=code.replace('val last=dao.getTask("r4-a")','val last=dao.getAllTasks().single()')
code=code.replace('s.log("reopen")','''s.log("reopen")
            val checkpoint=db.plannerDao().getAllTasks().single()
            val envelope=JSONObject(checkpoint.stageChainState)
            if(partial) {
                check(checkpoint.status=="FAILED" && envelope.has("partialOffered") && !envelope.optBoolean("closed"))
            } else {
                check(checkpoint.status=="SUCCEEDED" && envelope.getBoolean("closed"))
                check((checkpoint.stepsJson=="[]")==(k=="holdStale"))
            }
            check(checkpoint==last)
            s.log("preserved",if(partial) "partial" else "closed")''')
code+=''.join(f'    @Test fun hold{x}()=runCase("hold{x}","000")\n' for x in ['Full','Stale','Partial','Voice'])
out.write_text(code+'}\n')
for path in (main,out):
    print(hashlib.sha256(path.read_bytes()).hexdigest(),path)
