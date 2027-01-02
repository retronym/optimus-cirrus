import java.nio.file.*; import java.util.*; import org.objectweb.asm.*; import org.objectweb.asm.tree.*;
/** StubCheck <classes>: the calls that still reach a method which throws "needs to be compiled with optimus plugin". The plugin should have
 *  replaced each of them, so whatever this prints compiles and then fails when it runs. Prints: the class with the call, and the method. */
public class StubCheck {
  public static void main(String[] a) throws Exception {
    var classes = new TreeMap<String, ClassNode>();
    for (var dir : a[0].split(":")) if (Files.exists(Path.of(dir))) try (var files = Files.walk(Path.of(dir))) {
      for (var f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".class"))::iterator) {
        var c = new ClassNode(); new ClassReader(Files.readAllBytes(f)).accept(c, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG); classes.putIfAbsent(c.name, c); } }
    var stubs = new HashSet<String>(); int before;
    do { before = stubs.size(); // forwarders to stubs are stubs too
      for (var c : classes.values()) for (var m : c.methods) { int n = 0; boolean stub = false;
        for (var i : m.instructions) if (i instanceof MethodInsnNode q) { n++; stub |= q.owner.equals("optimus/core/package$") && q.name.startsWith("needsPlugin") || q.name.equals(m.name) && isStub(classes, stubs, q); }
        if (stub && n <= 2) stubs.add(c.name + "." + m.name + m.desc); }
    } while (stubs.size() > before);
    var out = new TreeSet<String>();
    for (var c : classes.values()) for (var m : c.methods) if (!stubs.contains(c.name + "." + m.name + m.desc))
      for (var i : m.instructions) if (i instanceof MethodInsnNode q && isStub(classes, stubs, q)) out.add(c.name.replaceAll("\\$.*", "") + " | " + q.owner + "." + q.name);
    out.forEach(System.out::println);
  }
  static boolean isStub(Map<String, ClassNode> classes, Set<String> stubs, MethodInsnNode q) {
    var todo = new ArrayDeque<String>(List.of(q.owner));
    while (!todo.isEmpty()) { var n = todo.pop(); if (stubs.contains(n + "." + q.name + q.desc)) return true;
      var c = classes.get(n); if (c == null) continue; for (var m : c.methods) if (m.name.equals(q.name) && m.desc.equals(q.desc) && (m.access & Opcodes.ACC_ABSTRACT) == 0) return false;
      if (c.superName != null) todo.add(c.superName); todo.addAll(c.interfaces); }
    return false; }
}
