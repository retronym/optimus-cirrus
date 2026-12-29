package com.google.cloud.tools.jib.api;
import java.util.Optional;
public class ImageReference {
  private final String repository, tag;
  private ImageReference(String r, String t) { repository = r; tag = t; }
  public static ImageReference parse(String s) throws InvalidImageReferenceException {
    if (s.isEmpty() || s.contains(" ")) throw new InvalidImageReferenceException(s);
    int c = s.lastIndexOf(':'), sl = s.lastIndexOf('/');
    return c > sl ? new ImageReference(s.substring(0, c), s.substring(c + 1)) : new ImageReference(s, null);
  }
  public Optional<String> getTag() { return Optional.ofNullable(tag); }
  public String getRepository() { return repository; }
}
