package bench;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.*;

@State(Scope.Thread) @BenchmarkMode(Mode.AverageTime) @OutputTimeUnit(TimeUnit.MICROSECONDS)
public class GraphBench {
  int seed;
  @Setup public void setup() {
    optimus.platform.EvaluationContext.initializeWithoutRuntime();
    Runs.setup();
    // Every variant has to compute the same values. Skipping this shows how much the check itself affects a case, through the JIT's profiles.
    if (Boolean.getBoolean("bench.skipCheck")) return;
    String got = Runs.cacheHits() + " " + Runs.asyncCalls(-1) + " " + Runs.cachedPaths(-1) + " " + Runs.sequentialFold() + " " + Runs.tweaks() + " " + Runs.parallelMap(-1) + " " + Runs.parallelTree(-1) + " " + Runs.requests(-1) + " " + Runs.noNodes(-1);
    System.out.println("results " + got);
  }
  @Benchmark public int cacheHits() { return Runs.cacheHits(); }
  @Benchmark public int asyncCalls() { return Runs.asyncCalls(++seed); }
  @Benchmark public int cachedPaths() { return Runs.cachedPaths(++seed); }
  @Benchmark public int sequentialFold() { return Runs.sequentialFold(); }
  @Benchmark public int tweaks() { return Runs.tweaks(); }
  @Benchmark public int parallelMap() { return Runs.parallelMap(++seed); }
  @Benchmark public int parallelTree() { return Runs.parallelTree(++seed); }
  @Benchmark public int requests() { return Runs.requests(++seed); }
  @Benchmark public int noNodes() { return Runs.noNodes(++seed); }
  /** The same Java code in every variant. It differs between runs only when the machine's speed does. */
  @Benchmark public int machineSpeed() { int h = ++seed; for (int i = 0; i < 20000; i++) h = h * 31 + (h >>> 7); return h; }
}
