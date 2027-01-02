package optimus.platform.partial.rollout;

/** Stands in for a class that the public export lacks. No user is in a partial rollout. */
public class PartialRollout {
  public static boolean isEligible(String user, String feature, int percent) { return false; }
}
