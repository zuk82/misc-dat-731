from pathlib import Path
import sys
p=Path(sys.argv[1])
s=p.read_text()
k='Recorder31.sink={k,n->event("io",k,n)}'
assert s.count(k)==1
p.write_text(s.replace(k,'''Recorder31.sink={k,n->
            event("io",k,n)
            if(main() && phase=="click" && k in listOf("scope","mode","recovery","validation"))
                event("origin",k,Thread.currentThread().stackTrace.filter {
                    it.className.startsWith("com.example.asu") && !it.className.contains("Probe31")
                }.take(8).map { it.fileName+":"+it.lineNumber })
        }'''))
