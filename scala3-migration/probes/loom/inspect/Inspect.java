package optimus.graph.loom;

import java.nio.file.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Runs the loom transform on class files and prints what the runtime will be told about nodes and lambdas. */
public class Inspect {
  public static void main(String[] files) throws Exception {
    for (var f : files) {
      var cls = new ClassNode();
      new ClassReader(Files.readAllBytes(Path.of(f))).accept(cls, ClassReader.EXPAND_FRAMES);
      new LoomAdapter(cls).transform();
      System.out.println(cls.name);
      for (var m : cls.methods)
        for (var i : m.instructions) {
          if (!(i instanceof InvokeDynamicInsnNode)) continue;
          var indy = (InvokeDynamicInsnNode) i;
          if (m.name.equals(LoomConfig.DESERIALIZE)) {
            var a = indy.bsmArgs;
            System.out.println("  lambda " + ((Handle) a[1]).getName() + " name=" + a[4] + " column=" + (a[7].equals(Integer.MIN_VALUE) ? "none" : a[7]) + " trivial=" + (((Integer) a[3]) != 0));
          } else if (indy.bsm.getOwner().endsWith("LambdaMetafactory")) System.out.println("  untouched lambda " + ((Handle) indy.bsmArgs[1]).getName() + " via " + indy.bsm.getName());
          else if (m.name.endsWith("$newNode")) System.out.println("  node " + ((Handle) indy.bsmArgs[0]).getName());
        }
    }
  }
}
