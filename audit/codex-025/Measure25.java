import java.lang.management.ManagementFactory;
public class Measure25 {
 public static void main(String[] args) throws Exception {
  var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
  var m = Class.forName("com.example.asu.chat.Matrix25");
  var test = m.getDeclaredConstructor().newInstance();
  var run=m.getMethod("matrix");
  for (int i=0;i<4;i++) {
   long start=bean.getCurrentThreadAllocatedBytes(),cpu=bean.getCurrentThreadCpuTime();
   run.invoke(test);
   long bytes=bean.getCurrentThreadAllocatedBytes()-start;
   System.out.println("WHOLE25|"+i+"|"+bytes+"|"+(bean.getCurrentThreadCpuTime()-cpu));
  }
 }
}
