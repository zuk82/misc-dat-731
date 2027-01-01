import java.lang.instrument.*;
import java.security.ProtectionDomain;
import jdk.internal.org.objectweb.asm.*;
/** Test JVM only. Timestamp the false branch of unchanged() before invalidated(). */
public final class Observer {
    public static void premain(String args, Instrumentation jvm) {
        jvm.addTransformer(new ClassFileTransformer() {
            public byte[] transform(ClassLoader loader, String name, Class<?> prior, ProtectionDomain pd, byte[] input) {
                String chat = "com/example/asu/chat/";
                if (name == null || !name.startsWith(chat+"SearchHandoff$offer$")) return null;
                ClassReader cr = new ClassReader(input);
                ClassWriter out = new ClassWriter(cr, 0);
                cr.accept(new ClassVisitor(Opcodes.ASM8,out) {
                    public MethodVisitor visitMethod(int flags,String n,String d,String sig,String[] ex) {
                        MethodVisitor v=super.visitMethod(flags,n,d,sig,ex);
                        return new MethodVisitor(Opcodes.ASM8,v) {
                            public void visitMethodInsn(int op,String owner,String method,String desc,boolean itf) {
                                if (owner.equals(chat+"SearchHandoff") && method.equals("invalidated"))
                                    super.visitMethodInsn(Opcodes.INVOKESTATIC,chat+"Clock42","conflict","()V",false);
                                super.visitMethodInsn(op,owner,method,desc,itf);
                            }
                        };
                    }
                },0);
                return out.toByteArray();
            }
        });
    }
}
