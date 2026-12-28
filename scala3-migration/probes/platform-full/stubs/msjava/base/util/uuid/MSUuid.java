package msjava.base.util.uuid;

import java.nio.ByteBuffer;
import java.util.UUID;

public class MSUuid implements java.io.Serializable, Comparable<MSUuid> {
  public enum UuidType { Type1, Type4 }
  private final UUID id;
  public MSUuid() { id = UUID.randomUUID(); }
  public MSUuid(String s) { id = UUID.fromString(s); }
  public MSUuid(boolean b) { this(); }
  public MSUuid(UuidType t, boolean b) { this(); }
  public MSUuid(byte[] b, boolean x) { ByteBuffer bb = ByteBuffer.wrap(b); id = new UUID(bb.getLong(), bb.getLong()); }
  public int compareTo(MSUuid o) { return id.compareTo(o.id); }
  public static UUID generateJavaUUID() { return UUID.randomUUID(); }
  public byte[] asBytes() { return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array(); }
  public String asString() { return id.toString(); }
  public String asDCEString() { return id.toString(); }
  public boolean isTrueBase64() { return false; }
  @Override public String toString() { return id.toString(); }
  @Override public boolean equals(Object o) { return o instanceof MSUuid && ((MSUuid) o).id.equals(id); }
  @Override public int hashCode() { return id.hashCode(); }
}
