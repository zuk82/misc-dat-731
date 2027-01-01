set -eu
d=audit/codex-031/r2/0
base=${RUNNER_TEMP:?}
w=$(mktemp -d "$base/race.XXXXXX")
echo "$w"
cp "$base/d1-classpath" "$w/"
ln -s "$base/sdk" "$w/sdk"
export RUNNER_TEMP=$w
cp app/src/test/kotlin/com/example/asu/chat/Outer*kt "$w/"
sed -i 's/sdk=\[33\]/sdk=[35]/' "$w/Outer30Test.kt"
python3 - "$w/OuterSql30.kt" <<'PY'
import sys,pathlib
p=pathlib.Path(sys.argv[1])
s=p.read_text().replace('val turn = object:', 'val delayed=AtomicBoolean(); val turn = object:').replace('            Looper.myLooper()!=Looper.getMainLooper()','''            (Looper.myLooper()!=Looper.getMainLooper()).also { worker ->
                if(worker && empty.get() && case=="fullRace" && conflictOwner.get()!=null && conflictOwner.get()==context[kotlinx.coroutines.CoroutineName]?.name && delayed.compareAndSet(false,true)){
                    log("blocked")
                    Thread.sleep(1665)
                    log("dispatcher")
                }
            }''')
p.write_text(s)
PY
export FILES=$(echo "$w"/Outer*kt)
sed 's/K2JVMCompiler -no-stdlib/K2JVMCompiler -module-name app_debug -no-stdlib/' audit/codex-030/r4/run.sh >"$w/run.sh"
bash "$w/run.sh" trial Outer30Test fullRace partialRace twice second
