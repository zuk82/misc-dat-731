// Test-only markers at the call to withContext and the first instruction of its block.
// Only write class copies into the observer directory. Never modify the Gradle jar.
import java.nio.file.*;
import java.util.jar.*;
import jdk.internal.org.objectweb.asm.*;
import static jdk.internal.org.objectweb.asm.Opcodes.*;

public class Dispatch {
    static final String DIR = "com/example/asu/chat/";
    static final String LOG = DIR + "Recorder31";

    public static void main(String[] args) throws Exception {
        try (JarFile jar = new JarFile(args[0])) {
            for (var entries = jar.entries(); entries.hasMoreElements();) {
                var file = entries.nextElement();
                String path = file.getName();
                if (!path.matches(DIR + "(AsuChatOrchestrator|LocalDelivery|Countdown)(\\$.*)?\\.class")) continue;
                ClassReader reader = new ClassReader(jar.getInputStream(file));
                ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
                String tag = reader.getClassName().substring(DIR.length());
                reader.accept(new ClassVisitor(ASM8, writer) {
                    @Override public MethodVisitor visitMethod(int flags, String name, String sig,
                                                              String generic, String[] exceptions) {
                        return new MethodVisitor(ASM8,super.visitMethod(flags,name,sig,generic,exceptions)) {
                            void marker(String text) {
                                mv.visitLdcInsn(text);
                                mv.visitMethodInsn(INVOKESTATIC,LOG,"mark","(Ljava/lang/String;)V",false);
                            }
                            @Override public void visitCode() {
                                super.visitCode();
                                if (name.equals("invokeSuspend")) marker("run:"+tag);
                            }
                            @Override public void visitMethodInsn(int op,String target,String fn,String desc,boolean itf) {
                                if (target.startsWith("kotlinx/coroutines/BuildersKt") && fn.equals("withContext")) {
                                    // ..., context, block, continuation -> ..., context, block, continuation, block
                                    mv.visitInsn(DUP2);
                                    mv.visitInsn(POP);
                                    mv.visitMethodInsn(INVOKESTATIC,LOG,"queued","(Ljava/lang/Object;)V",false);
                                }
                                if (target.endsWith("/DeliveryAuthority$Offer") && fn.equals("take")) marker("beforeCAS");
                                if (target.endsWith("/DeliveryAuthority$Window") && fn.equals("arm")) marker("arm");
                                if (target.endsWith("/ChatOrchestratorListener") && fn.startsWith("on"))
                                    marker("before:"+fn);
                                super.visitMethodInsn(op,target,fn,desc,itf);
                                if (target.endsWith("/DeliveryAuthority$Offer") && fn.equals("take")) marker("afterCAS");
                                if (target.endsWith("/ChatOrchestratorListener") && fn.startsWith("on"))
                                    marker("after:"+fn);
                            }
                        };
                    }
                },0);
                Path target = Path.of(args[1],path);
                Files.createDirectories(target.getParent());
                Files.write(target,writer.toByteArray(),StandardOpenOption.CREATE_NEW);
            }
        }
    }
}
