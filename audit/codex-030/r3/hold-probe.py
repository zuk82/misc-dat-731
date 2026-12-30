"""Generate a separate emergency-mode diagnostic only in a disposable patched worktree."""
from pathlib import Path
import subprocess, hashlib
src = Path('app/src/test/kotlin/com/example/asu/chat/Publication30Test.kt')
main = Path('app/src/main/kotlin/com/example/asu/chat/AsuChatOrchestrator.kt')
assert __debug__ and subprocess.check_output(['git','rev-parse','HEAD'],text=True).strip()=='08a238ce310e19afc0f2eabe14cf38dea1222f6f'
assert hashlib.sha256(src.read_bytes()).hexdigest()=='35bfb565eb51d500f20d99197b8c6f6431b8b9fc3edf73475e2a6d633f4848bc'
assert main.read_text().count('deliverSearch(')==1 and main.read_text().count('Unit // Emergency hold.')==3
code=src.read_text().split('    @Test fun dev_P1A')[0].replace('class Publication30Test','class EmergencyHoldTest')
# The disabled method cannot reach a delivery gate. Require zero final offers and a completed job, retaining validation for the partial CAS.
code=code.replace('if(p!=5) check(gate.await(10,TimeUnit.SECONDS))','check(rounds.get()==if(p==2) 1 else 0)')
code=code.replace('check(payloads.size==if(b && p !in 4..5) 0 else 1)', '''check(payloads.isEmpty() && calls.toList()==terms)
        check(hits.toList()==if(p==2) terms.take(1) else terms)
        check(model.get()==if(p==4) 1 else 0)
        check((0 until trace.length()).map { trace.getJSONObject(it) }.none {
            it.getString("k") in listOf("chat","speech","history") &&
                listOf("https://","Tujuan selesai","Semua hasil").any { token -> token in it.getString("v") }
        })
        println("HOLD|$key|web=${calls.size}|hits=${hits.size}|model=${model.get()}|closed=$closed|rounds=${rounds.get()}|final=0")''')
code+='''    @Test fun full()=episode(1,false,"sagu","aren")
    @Test fun partial()=episode(2,false,"kenari","kemiri")
    @Test fun initialSpeech()=episode(4,false,"cendana")
    @Test fun contenders()=episode(5,true,"kesturi")
}
'''
with src.with_name('EmergencyHoldTest.kt').open('x') as f: f.write(code)
