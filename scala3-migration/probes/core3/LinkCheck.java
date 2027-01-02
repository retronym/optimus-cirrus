import java.nio.file.*; import java.util.*; import java.util.stream.*; import org.objectweb.asm.*;
/** LinkCheck CLASSPATH DIR...: references in DIR's classes to methods and fields that the class path does not have, which fail only when run. */
public class LinkCheck {
  record C(String sup, List<String> ifs, Set<String> members, boolean poly) {}
  static final Map<String, Optional<C>> cache = new java.util.concurrent.ConcurrentHashMap<>(); static ClassLoader cl;
  static Optional<C> load(String n) {
    var c = cache.get(n); if (c != null) return c;
    try (var in = cl.getResourceAsStream(n + ".class")) {
      if (in == null) c = Optional.empty(); else {
        var m = new HashSet<String>(); String[] sup = {null}; var ifs = new ArrayList<String>();
        new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
          public void visit(int v, int a, String nm, String s, String su, String[] i) { sup[0] = su; if (i != null) ifs.addAll(List.of(i)); }
          public MethodVisitor visitMethod(int a, String nm, String d, String s, String[] e) { m.add(nm + d); return null; }
          public FieldVisitor visitField(int a, String nm, String d, String s, Object v) { m.add(nm + ":" + d); return null; }
        }, ClassReader.SKIP_CODE);
        c = Optional.of(new C(sup[0], ifs, m, n.equals("java/lang/invoke/MethodHandle") || n.equals("java/lang/invoke/VarHandle")));
      } } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
    cache.put(n, c); return c; }
  // null: a class on the way is missing
  static Boolean has(String o, String key) {
    if (o.startsWith("[")) return true; var c = load(o); if (c.isEmpty()) return null;
    if (c.get().poly || c.get().members.contains(key)) return true; Boolean r = false;
    for (String s : Stream.concat(Stream.ofNullable(c.get().sup), c.get().ifs.stream()).toList()) { var x = has(s, key); if (Boolean.TRUE.equals(x)) return true; if (x == null) r = null; }
    if (Boolean.FALSE.equals(r) && c.get().sup != null && has("java/lang/Object", key) == Boolean.TRUE && !o.equals("java/lang/Object")) return true;
    return r; }
  public static void main(String[] a) throws Exception {
    cl = new java.net.URLClassLoader(Arrays.stream(a[0].split(":")).filter(s -> !s.isEmpty()).map(s -> { try { return Path.of(s).toUri().toURL(); } catch (Exception e) { throw new RuntimeException(e); } }).toArray(java.net.URL[]::new), ClassLoader.getPlatformClassLoader());
    var bad = new TreeMap<String, TreeSet<String>>(); int n = 0;
    for (int i = 1; i < a.length; i++) try (var s = Files.walk(Path.of(a[i]))) { for (Path p : (Iterable<Path>) s.filter(x -> x.toString().endsWith(".class"))::iterator) { n++;
      var cr = new ClassReader(Files.readAllBytes(p)); String me = cr.getClassName();
      cr.accept(new ClassVisitor(Opcodes.ASM9) { public MethodVisitor visitMethod(int x, String nm, String d, String sg, String[] e) { return new MethodVisitor(Opcodes.ASM9) {
        void chk(String o, String k) { Boolean r = has(o, k); if (r != Boolean.TRUE) bad.computeIfAbsent((r == null ? "CLASS  " : "MEMBER ") + o + " " + (r == null ? "" : k), z -> new TreeSet<>()).add(me + "." + nm); }
        void cls(Type y) { while (y.getSort() == Type.ARRAY) y = y.getElementType(); if (y.getSort() == Type.OBJECT && load(y.getInternalName()).isEmpty()) bad.computeIfAbsent("CLASS  " + y.getInternalName() + " ", z -> new TreeSet<>()).add(me + "." + nm); }
        public void visitTypeInsn(int op, String y) { cls(Type.getObjectType(y)); }
        public void visitLdcInsn(Object v) { if (v instanceof Type y && y.getSort() != Type.METHOD) cls(y); }
        public void visitMethodInsn(int op, String o, String m, String ds, boolean itf) { chk(o, m + ds); }
        public void visitFieldInsn(int op, String o, String f, String ds) { chk(o, f + ":" + ds); }
        public void visitInvokeDynamicInsn(String m, String ds, Handle b, Object... args) { for (Object g : args) if (g instanceof Handle h) chk(h.getOwner(), h.getName() + (h.getTag() <= Opcodes.H_PUTSTATIC ? ":" : "") + h.getDesc()); }
      }; } }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES); } }
    bad.forEach((k, v) -> System.out.println(k + "\n    " + v.size() + ": " + v.stream().limit(3).collect(Collectors.joining(", "))));
    System.out.println(n + " classes, " + bad.keySet().stream().filter(k -> k.startsWith("MEMBER")).count() + " missing members, " + bad.keySet().stream().filter(k -> k.startsWith("CLASS")).count() + " missing classes"); }
}
