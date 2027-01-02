#!/bin/bash
# Extra audit-only transport probes on the checked-out production JAR.
set -eu
w=${RUNNER_TEMP:?}
export FILES="$w/NetworkR21.kt"
sed -e '/^import android.app.Application/a import com.example.asu.ExecutionControl' \
 -e 's/class TransportBudgetR21Test/class NetworkR21/' \
 -e 's/"rate","direct"/"rate","direct","timeout","stop"/' \
 -e '/"partial" -> emit/i\                            "timeout" -> throw java.net.SocketTimeoutException()\n                            "stop" -> ExecutionControl.change(RuntimeEnvironment.getApplication(), ExecutionControl.State.ACTIVE, ExecutionControl.State.STOPPED)' \
 -e 's/"valid", "rate" ->/"valid", "rate", "timeout" ->/' \
 -e 's/stage == "valid" ||/stage == "valid" || stage == "timeout" ||/' \
 -e '/val work = brain.streamThink/i\            if (stage == "stop") check(ExecutionControl.state(RuntimeEnvironment.getApplication()) == ExecutionControl.State.ACTIVE)' \
 -e '/val result = runCatching/a\            if (stage == "stop") check(ExecutionControl.state(RuntimeEnvironment.getApplication()) == ExecutionControl.State.STOPPED)' \
 app/src/test/kotlin/com/example/asu/chat/TransportBudgetR21Test.kt >"$FILES"
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/' audit/codex-030/r4/run.sh >"$w/network.sh"
bash "$w/network.sh" network57 NetworkR21
grep '^R21 ' "$w/network57.log"
