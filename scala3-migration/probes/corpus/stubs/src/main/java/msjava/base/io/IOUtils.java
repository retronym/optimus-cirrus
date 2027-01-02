package msjava.base.io;

import java.io.*;

public class IOUtils {
  public static byte[] readBytes(InputStream i) throws IOException { return i.readAllBytes(); }
  public static void copy(InputStream i, OutputStream o, int size) throws IOException { i.transferTo(o); }
}
