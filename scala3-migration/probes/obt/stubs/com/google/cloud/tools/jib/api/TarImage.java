package com.google.cloud.tools.jib.api;
public class TarImage {
  public static TarImage at(java.nio.file.Path p) { return new TarImage(); }
  public TarImage named(String n) throws InvalidImageReferenceException { ImageReference.parse(n); return this; }
}
