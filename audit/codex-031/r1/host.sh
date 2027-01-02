#!/bin/bash
set -euo pipefail
d=$(mktemp -d "${RUNNER_TEMP:?}/host.XXXXXXXX")
src=app/src/main/kotlin/com/example/asu/core
lib="$GRADLE_USER_HOME/caches/modules-2/files-2.1"
cp=$(cat "$RUNNER_TEMP/d1-classpath")
compiler=$(find "$lib"/org.jetbrains.kotlin/kotlin-compiler-embeddable/1.9.24 "$lib"/org.jetbrains.intellij.deps/trove4j "$lib"/org.jetbrains.kotlin/kotlin-script-runtime/1.9.24 -name '*.jar' | paste -sd:)
java -cp "$compiler:$cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 -classpath "$cp" -d "$d" "$src/DeliveryAuthority.kt" "$src/ProcessLease.kt" "$(dirname "$0")/HostAuthority.kt"
python3 - "$d" "$d:$cp" <<'PY'
import subprocess as sp,sys
args=['java','-cp',sys.argv[2],'com.example.asu.core.HostAuthorityKt',sys.argv[1]]
p=sp.Popen(args+['owner'],stdin=sp.PIPE,stdout=sp.PIPE,text=True)
assert p.stdout.readline().strip()=='lease=true' and p.stdout.readline().strip()=='armed'
for expected in (False,True):
    rival=sp.Popen(args+['probe'],stdout=sp.PIPE,text=True)
    out=rival.communicate(timeout=30)[0].strip()
    print('ownerPID',p.pid,'contenderPID',rival.pid,out)
    assert rival.pid!=p.pid and rival.returncode==0 and out=='lease='+str(expected).lower()
    if not expected:
        print(p.communicate('revoke\n',timeout=60)[0].strip())
        assert p.returncode==0
PY
