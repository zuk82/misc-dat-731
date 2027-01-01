import java.util.*;
import java.util.jar.*;
import jdk.internal.org.objectweb.asm.*;
import jdk.internal.org.objectweb.asm.tree.*;
import jdk.internal.org.objectweb.asm.tree.analysis.*;
/** Symbolic callback producer in one method. Never records constants. */
public class Origin implements Opcodes {
 static String fun="kotlin/jvm/functions/Function";
 static class Sources extends SourceInterpreter {
    Sources(){super(ASM8);}
    final AbstractInsnNode top=new InsnNode(NOP);
    public SourceValue merge(SourceValue a,SourceValue b){
      if(a==b)return a;
      if(a.insns.contains(top)||b.insns.contains(top)||a.insns.size()>32||b.insns.size()>32)return new SourceValue(Math.min(a.size,b.size),top);
      return super.merge(a,b);
    }
    public SourceValue copyOperation(AbstractInsnNode i,SourceValue v){return v;}
    public SourceValue unaryOperation(AbstractInsnNode i,SourceValue v){
      return i.getOpcode()==CHECKCAST?v:super.unaryOperation(i,v);
    }
    public SourceValue newParameterValue(boolean instance,int slot,Type t){
      return new SourceValue(t.getSize(),new VarInsnNode(ALOAD,slot));
    }
 }
 static String source(SourceValue v){
    TreeSet<String> all=new TreeSet<>();
    for(var i:v.insns){
      if(i instanceof FieldInsnNode f)all.add("field:"+f.owner+"."+f.name);
      else if(i instanceof VarInsnNode x)all.add("slot:"+x.var);
      else if(i instanceof TypeInsnNode t)all.add("type:"+t.desc);
      else if(i instanceof MethodInsnNode m)all.add("return:"+m.owner+"."+m.name+m.desc);
      else if(i instanceof InvokeDynamicInsnNode d){
        for(Object a:d.bsmArgs)if(a instanceof Handle h)all.add("handle:"+h.getOwner()+"."+h.getName()+h.getDesc());
      }else all.add("opcode:"+i.getOpcode());
    }
    return all.isEmpty()?"unknown":String.join("|",all);
 }
 static void inspect(String c,MethodNode m)throws Exception{
    var code=m.instructions.toArray();
    boolean use=Type.getReturnType(m.desc).getDescriptor().startsWith("L"+fun);
    for(var i:code)if(i instanceof MethodInsnNode k && (k.owner.startsWith(fun)||k.desc.contains(fun)) ||
       i instanceof FieldInsnNode f && f.desc.contains(fun))use=true;
    if(!use)return;
    var frames=new Analyzer<SourceValue>(new Sources()).analyze(c,m);
    int q=0;
    for(int j=0;j<code.length;j++){
      var i=code[j];var frame=frames[j];
      if(i instanceof InvokeDynamicInsnNode d){
        q++;
        for(Object a:d.bsmArgs)if(a instanceof Handle h){
          q++;
          var args=Type.getArgumentTypes(d.desc);
          int slot=0;
          for(int u=0;u<args.length;u++){
            if(frame!=null && h.getTag()==H_INVOKESTATIC && args[u].getDescriptor().startsWith("L"+fun))
              emit(c,m,q,"pass",h.getOwner()+"."+h.getName()+h.getDesc()+"#"+slot,frame,args.length-u);
            slot+=args[u].getSize();
          }
        }
      }
      if(i instanceof FieldInsnNode f && (i.getOpcode()==PUTFIELD||i.getOpcode()==PUTSTATIC)){
        q++;
        if((f.desc.contains(fun) || f.name.startsWith("L$")) && frame!=null)emit(c,m,q,"assign",f.owner+"."+f.name,frame,1);
      }
      if(i instanceof MethodInsnNode k){
        q++;if(frame==null)continue;
        var args=Type.getArgumentTypes(k.desc);
        if(k.owner.startsWith(fun))emit(c,m,q,"invoke",k.owner+"."+k.name+k.desc,frame,args.length+1);
        int slot=(i.getOpcode()==INVOKESTATIC?0:1);
        for(int a=0;a<args.length;a++){
          if(args[a].getDescriptor().startsWith("L"+fun) || (args[a].getDescriptor().equals("Ljava/lang/Object;") && (k.name.equals("create") || k.name.equals("invoke")) && !k.owner.startsWith(fun)))emit(c,m,q,"pass",k.owner+"."+k.name+k.desc+"#"+slot,frame,args.length-a);
          slot+=args[a].getSize();
        }
      }
      if(i.getOpcode()==ARETURN && Type.getReturnType(m.desc).getDescriptor().startsWith("L"+fun) && frame!=null)
        emit(c,m,q,"return",c+"."+m.name+m.desc,frame,1);
    }
 }
 static void emit(String c,MethodNode m,int q,String kind,String key,Frame<SourceValue> f,int depth){
   System.out.println(String.join("\t",c,m.name,m.desc,""+q,kind,key,source(f.getStack(f.getStackSize()-depth))));
 }
 public static void main(String[] jars)throws Exception{
   for(String path:jars)try(JarFile jar=new JarFile(path)){
     for(var e:Collections.list(jar.entries()))if(e.getName().endsWith(".class"))try(var in=jar.getInputStream(e)){
       new ClassReader(in).accept(new ClassVisitor(ASM8){
         String c;
         public void visitPermittedSubclassExperimental(String n){}
         public void visit(int v,int f,String name,String s,String parent,String[] itf){c=name;}
         public MethodVisitor visitMethod(int f,String n,String d,String s,String[] ex){
           return new MethodNode(ASM8,f,n,d,s,ex){
             public void visitEnd(){try{inspect(c,this);}catch(Exception e){throw new RuntimeException(c+"."+n,e);}}
           };
         }
       },ClassReader.SKIP_FRAMES);
     }
   }
 }
}
