#!/bin/bash
# Standalone source attribution on the original lifecycle test. No timings for acceptance.
set -euo pipefail
root=$(pwd)
r=$root/audit/codex-031/r1
d=$r/t1/d14
w=$(mktemp -d "${RUNNER_TEMP:?}/writer.XXXXXX")
export RUNNER_TEMP=$w
cp "$2/d1-classpath" "$w/"
ln -s "$(realpath "$2/sdk")" "$w/sdk"
bash "$r/t1/kirim/harness.sh"
python3 -B "$d/adapt.py" "$w/h"
cd "$1"
git rev-parse HEAD HEAD:app/src/main
python3 -B "$w/h/instrument.py" "$w/src"
cat >"$w/src/Recorder.kt" <<'KT'
package com.example.asu.chat
import android.os.Looper

object Recorder31 {
    var phase = ""
    fun note(op:String) {
        if (phase!="" && Looper.getMainLooper()==Looper.myLooper()) println("CONTROL $phase $op")
    }
    inline fun <T> read(op:String, f:()->T):T { note(op); return f() }
}
KT
python3 - "$w/src/Controls.kt" <<'PY'
import sys,pathlib
p=pathlib.Path(sys.argv[1])
s=pathlib.Path('app/src/test/kotlin/com/example/asu/G003LifecycleTest.kt').read_text()
i=s.index('    @Test fun dispatchControlsSurviveBackgroundAndRecreation')
j=s.index('    @Test',i+10)
body=s[i:j]
for name,part in [('pause','check(pause.performClick())'),('resume','check(button(R.id.pauseDispatch).performClick())'),('stop','check(f.requireView().findViewById<View>(R.id.stopDispatch).performClick())'),('new','check(button(R.id.pauseDispatch).performClick())')]:
    target='\n        '+part+'\n'
    assert target in body
    index=body.rindex(target) if name=="new" else body.index(target)
    body=body[:index]+body[index:].replace(target,'\n        com.example.asu.chat.Recorder31.phase="'+name+'"'+target+'        com.example.asu.chat.Recorder31.phase=""\n',1)
p.write_text((s[:i]+body+s[j:]).replace('class G003LifecycleTest {','class ControlWriter31 {'))
PY
sed 's/com.example.asu.chat./com.example.asu./' audit/codex-030/r4/RunR4.java >"$w/RunR4.java"
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/;s/java -Xmx2g/java -XX:TieredStopAtLevel=1 -Xmx2g/;s|audit/codex-030/r4/RunR4.java|"$W/RunR4.java"|' audit/codex-030/r4/run.sh >"$w/run.sh"
FILES="$w/src/Controls.kt $w/src/ExecutionControl.kt $w/src/Recorder.kt" bash "$w/run.sh" writer ControlWriter31 dispatchControlsSurviveBackgroundAndRecreation
grep '^CONTROL' "$w/writer.log" |sort|uniq -c
