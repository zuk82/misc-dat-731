// Insert counters in test copies only. Count calls, no filenames and no operand data.
import java.nio.file.*;
import java.util.jar.JarFile;
import org.objectweb.asm.*;
public class ObserveFiles {
    public static void main(String[] args) throws Exception {
        try (JarFile jar = new JarFile(args[0])) {
            for (var file : java.util.Collections.list(jar.entries())) {
                String path = file.getName();
                if (!path.startsWith("com/example/asu/") || !path.endsWith(".class")) continue;
                var r = new ClassReader(jar.getInputStream(file));
                var writer = new ClassWriter(r,ClassWriter.COMPUTE_MAXS);
                var changes = new int[1];
                r.accept(new ClassVisitor(Opcodes.ASM9,writer) {
                    public MethodVisitor visitMethod(int f,String name,String sig,String desc,String[] ex) {
                        return new MethodVisitor(Opcodes.ASM9,super.visitMethod(f,name,sig,desc,ex)){
                            public void visitMethodInsn(int code,String owner,String fn,String sig,boolean itf) {
                                if ((owner.startsWith("java/io/File") && !owner.equals("java/io/FileFilter")
                                    && !(fn.equals("<init>") && owner.equals("java/io/File"))
                                    && !fn.matches("getPath|getName|getParent|getAbsolutePath|toString|equals|hashCode|getParentFile|getAbsoluteFile|toURI"))
                                    || owner.startsWith("kotlin/io/FilesKt") || owner.equals("java/nio/file/Files")
                                    || owner.equals("java/io/RandomAccessFile")) {
                                    changes[0]++;
                                    mv.visitLdcInsn(owner+"."+fn);
                                    mv.visitMethodInsn(Opcodes.INVOKESTATIC,"com/example/asu/chat/Recorder31","note","(Ljava/lang/String;)V",false);
                                }
                                super.visitMethodInsn(code,owner,fn,sig,itf);
                            }
                        };
                    }
                },0);
                if (changes[0]>0) {
                    var dest=Path.of(args[1],path);
                    Files.createDirectories(dest.getParent());
                    Files.write(dest,writer.toByteArray());
                }
            }
        }
    }
}
