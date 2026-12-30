"""Additional cost instrumentation for disposable worktrees. Source of the release is untouched."""
from pathlib import Path
import sys
fixture=Path('app/src/test/kotlin/com/example/asu/chat/Challenge30Test.kt')
if len(sys.argv)!=2:
    raise SystemExit('pass the path of a disposable checkout')
target=Path(sys.argv[1])/fixture
assert target.resolve()!=fixture.resolve() and target.is_file()
s=fixture.read_text()
marker='                if(query.trimStart().startsWith("SELECT",true)) {'
assert s.count(marker)==1
s=s.replace('val roots=AtomicInteger()','''val roots=AtomicInteger()
        val trace=CopyOnWriteArrayList<String>()
        val keys=mutableMapOf<String,Int>()
        fun number(id:Any?)=synchronized(keys) { keys.getOrPut(id.toString()) { keys.size+1 } }''')
s=s.replace(marker,'''                val q=query.replace("`","").trim().uppercase()
                when {
                    q.startsWith("BEGIN") -> trace+="("
                    q.startsWith("END") -> trace+=")"
                    q.startsWith("SELECT * FROM PLANNER_TASKS WHERE TASKID =") -> trace+="R"+number(args.firstOrNull())
                    q.startsWith("INSERT") && "INTO PLANNER_TASKS" in q -> trace+="I"+number(args.firstOrNull())
                    q.startsWith("UPDATE OR ABORT PLANNER_TASKS") -> {
                        val op=if ("retired:v1" in args) "T" else "U"
                        trace+=op+number(args.firstOrNull())
                    }
                }
'''+marker)
s=s.replace('println("CH30\\t$data")','println("PROBE30|$id|"+trace.joinToString(" "))')
target.write_text(s)
