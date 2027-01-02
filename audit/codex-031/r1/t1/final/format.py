"""Compare the two lowercase byte renderings using the same inputs and order alternation."""
from pathlib import Path
import sys,gzip
assert __debug__
if sys.argv[1]=='adapt':
    p=Path('app/src/main/kotlin/com/example/asu/planner/EvidenceBinding.kt')
    src=p.read_text()
    mark='.joinToString("") { "%02x".format(it) }'
    assert src.count(mark)==1
    src=src.replace(mark,r'''.let { compareHex(it) }

    @OptIn(ExperimentalStdlibApi::class)
    private fun compareHex(b: ByteArray): String {
        val bean = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val i = serial.incrementAndGet()
        if (i == 1) {
            val all = ByteArray(256) { it.toByte() }
            check(all.toHexString() == all.joinToString("") { "%02x".format(it) })
            check(byteArrayOf().toHexString() == "")
            println("FORMAT31\tall256+empty")
        }
        val oldFirst = i % 2 == 0
        val id = Thread.currentThread().id
        fun encode(old: Boolean) = if(old) b.joinToString("") { "%02x".format(it) } else b.toHexString()
        val m0 = bean.getThreadAllocatedBytes(id)
        val t0 = bean.currentThreadCpuTime
        val first = encode(oldFirst)
        val t1 = bean.currentThreadCpuTime
        val m1 = bean.getThreadAllocatedBytes(id)
        val second = encode(!oldFirst)
        val t2 = bean.currentThreadCpuTime
        val m2 = bean.getThreadAllocatedBytes(id)
        check(first.length == 64 && first == second)
        println(listOf("FORMAT31",i,t1-t0,t2-t1,m1-m0,m2-m1).joinToString("\t"))
        return if (oldFirst) first else second
    }
    private val serial = java.util.concurrent.atomic.AtomicInteger()''')
    (Path(sys.argv[2])/p.name).write_text(src)
else:
    rows=gzip.open(sys.argv[2],'rt').read().splitlines()
    rows.remove('FORMAT31\tall256+empty')
    samples={}
    for r in rows:
        tag,n,a,b,c,d=r.split('\t')
        n,a,b,c,d=map(int,[n,a,b,c,d])
        assert n not in samples and tag=='FORMAT31' and min(a,b,c,d)>=0
        samples[n]=(a,b,c,d) if n%2==0 else (b,a,d,c)
    assert set(samples)==set(range(1,len(samples)+1)) and len(samples)>100
    print("all256+empty matched, every observed rendering identical, samples",len(samples))
    print("range N old_cpu_ns std_cpu_ns old_alloc_B std_alloc_B")
    for k,t in [('all',0),('after100',100)]:
        x=[v for i,v in samples.items() if i>t]
        print(k,len(x),*map(sum,zip(*x)))
