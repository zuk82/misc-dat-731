import java.util.*;
import java.util.jar.*;
import jdk.internal.org.objectweb.asm.*;
/** Baca kelas proyek tanpa classloading, tanpa nilai konstanta atau payload. */
public class Calls extends ClassVisitor {
  String cls,file="-";
  final Map<Integer,Integer> lines=new HashMap<>();
  Calls(){super(Opcodes.ASM8);}
  @Override public void visitPermittedSubclassExperimental(String name){out("P",cls,name);}
  static void out(String... f){System.out.println(String.join("\t",f));}
  public void visit(int v,int flags,String name,String sig,String parent,String[] itf){
    cls=name;out("K",name,parent,String.join(",",itf));
  }
  public void visitSource(String src,String debug){
    file=src;
    if(debug==null)return;
    boolean kd=false,ls=false;
    for(String s:debug.split("\n")){
      if(s.startsWith("*S "))kd=s.equals("*S KotlinDebug");
      if(s.startsWith("*"))ls=s.equals("*L");
      else if(ls && kd && s.contains(":")){
        String[] fields=s.split(":");
        int source=Integer.parseInt(fields[0].split("[#,]")[0]);
        String[] dest=fields[1].split(",");
        int at=Integer.parseInt(dest[0]),length=dest.length==1?1:Integer.parseInt(dest[1]);
        for(int i=0;i<length;i++)lines.put(at+i,source);
      }
    }
  }
  public MethodVisitor visitMethod(int f,String n,String desc,String sig,String[] ex){
    out("M",cls,file,n,desc);
    return new MethodVisitor(api){
      int line,idx;
      public void visitLineNumber(int number,Label l){line=lines.getOrDefault(number,number);}
      void call(String kind,String owner,String method,String d){
        out(kind,cls,file,n,desc,""+line,""+(++idx),owner,method,d);
      }
      public void visitMethodInsn(int op,String owner,String method,String d,boolean itf){
        call("C",owner,method,d);
      }
      public void visitInvokeDynamicInsn(String name,String d,Handle b,Object...args){
        call("D",b.getOwner(),name,d);
        for(Object x:args) if(x instanceof Handle h)call("H",h.getOwner(),h.getName(),h.getDesc());
      }
      public void visitFieldInsn(int op,String owner,String name,String d){
        if(op==Opcodes.PUTSTATIC||op==Opcodes.PUTFIELD)call("W",owner,name,d);
      }
    };
  }
  public static void main(String[] jars)throws Exception{
    for(String path:jars)try(JarFile jar=new JarFile(path)){
      var list=Collections.list(jar.entries());
      list.sort(Comparator.comparing(JarEntry::getName));
      for(var e:list)if(e.getName().endsWith(".class"))try(var in=jar.getInputStream(e)){
        new ClassReader(in).accept(new Calls(),ClassReader.SKIP_FRAMES);
      }
    }
  }
}
