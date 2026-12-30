import org.junit.runner.*;
public class RunR4 {
 public static void main(String[] args) throws Exception {
  int failures=0;
  Class<?> suite=Class.forName("com.example.asu.chat."+args[0]);
  if(args.length==1){
    Result r=new JUnitCore().run(suite);
    r.getFailures().forEach(f -> System.out.println("TEST "+f.getTestHeader()+"\n"+f.getTrace()));
    System.out.println("STATUS "+r.getRunCount()+" "+r.getFailureCount()+" "+r.getIgnoreCount());
    failures+=r.getFailureCount();
  }
  for(int i=1;i<args.length;i++){
    Result r=new JUnitCore().run(Request.method(suite,args[i]));
    r.getFailures().forEach(f -> System.out.println("TEST "+f.getTestHeader()+"\n"+f.getTrace()));
    System.out.println("STATUS "+args[i]+" "+r.getRunCount()+" "+r.getFailureCount()+" "+r.getIgnoreCount());
    failures+=r.getFailureCount();
  }
  System.exit(failures>0?1:0);
 }
}
