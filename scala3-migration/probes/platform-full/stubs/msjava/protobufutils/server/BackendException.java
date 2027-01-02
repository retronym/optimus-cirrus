package msjava.protobufutils.server;

public class BackendException extends RuntimeException {
  public BackendException(String m) { super(m); }
  public BackendException(String m, Throwable t) { super(m, t); }
}
