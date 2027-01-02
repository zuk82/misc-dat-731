"""Create a test-only overlay. No edits in the checkout or Gradle sources."""
from pathlib import Path
import sys
here=Path(__file__).resolve().parent
base=Path('app/src/main/kotlin/com/example/asu')
out=Path(sys.argv[1])
out.mkdir(exist_ok=False)
def overlay(path,edits):
    s=(base/path).read_text().replace('package com.example.asu\n','package com.example.asu\n',1)
    s=s.replace('\n','\nimport com.example.asu.chat.Recorder31\n',1)
    for a,b in edits:
        assert a in s,a
        s=s.replace(a,b)
    (out/Path(path).name).write_text(s)
overlay('ExecutionControl.kt',[(op, 'Recorder31.read("'+op+'") { '+op+' }') for op in
        ['marker(c).exists()', 'file.exists()', 'file.length()', 'file.readText()']]+[
        ('private fun needsRecovery(c: Context): Boolean {','private fun needsRecovery(c: Context): Boolean {\n        Recorder31.note("validation")')])
overlay('prefs/UserPrefs.kt',[(k+' = synchronized(CHAT_HISTORY_LOCK) {',k+' = Recorder31.read("'+op+'") { synchronized(CHAT_HISTORY_LOCK) {') for k,op in [
('fun currentChatHistoryScope(): ChatHistoryScope?', 'scope'),('fun recoveryScope(): ChatHistoryScope?', 'recovery')]]+[
('    // Reading an owner','    }\n    // Reading an owner'),
('    fun isCurrentChatHistoryScope','    }\n    fun isCurrentChatHistoryScope')])
overlay('monitor/ModeStore.kt',[('fun get(): AsuMode = synchronized(LOCK) { readUnlocked() }','fun get(): AsuMode = Recorder31.read("mode") { synchronized(LOCK) { readUnlocked() } }')])
overlay('chat/SearchHandoff.kt',[
 ('val acknowledged = listener.onSearchReady','Recorder31.note("offer:"+speech)\n            val acknowledged = listener.onSearchReady'),
 ('outcome = Outcome.ACCEPTED','Recorder31.note("taken:"+speech)\n                outcome = Outcome.ACCEPTED'),
 ('acknowledged && outcome == Outcome.ACCEPTED -> Outcome.ACCEPTED','acknowledged && outcome == Outcome.ACCEPTED -> Outcome.ACCEPTED.also { Recorder31.note("ack:"+speech) }')])
s=(here/'Probe.kt').read_text()
if (base/'chat/LocalDelivery.kt').exists():
    s=s.replace('// GAP_CALLBACK', (here/'callback.kt.txt').read_text())
(out/'Probe.kt').write_text(s)
