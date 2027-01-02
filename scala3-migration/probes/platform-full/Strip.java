import java.nio.file.*;
import org.objectweb.asm.*;

/** Copies classes without their class records, as if they had been compiled before the plugins wrote any. With "traits", only traits lose theirs. */
class Strip {
  public static void main(String[] args) throws Exception {
    Path from = Paths.get(args[0]), to = Paths.get(args[1]);
    boolean traits = args.length > 2 && args[2].equals("traits");
    int[] stripped = {0};
    try (var files = Files.walk(from)) {
      for (Path f : (Iterable<Path>) files.filter(Files::isRegularFile)::iterator) {
        Path out = to.resolve(from.relativize(f).toString());
        Files.createDirectories(out.getParent());
        byte[] bytes = Files.readAllBytes(f);
        if (f.toString().endsWith(".class")) {
          ClassReader r = new ClassReader(bytes);
          boolean keep = traits && (r.getAccess() & Opcodes.ACC_INTERFACE) == 0;
          ClassWriter w = new ClassWriter(0);
          r.accept(new ClassVisitor(Opcodes.ASM9, w) {
            @Override public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
              if (keep || !desc.endsWith("/ClassRecord;")) return super.visitAnnotation(desc, visible);
              stripped[0]++;
              return null;
            }
          }, 0);
          bytes = w.toByteArray();
        }
        Files.write(out, bytes);
      }
    }
    System.out.println(stripped[0] + " records removed");
  }
}
