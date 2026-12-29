package com.google.cloud.tools.jib.api;
public class DockerDaemonImage {
  public static DockerDaemonImage named(String n) throws InvalidImageReferenceException { ImageReference.parse(n); return new DockerDaemonImage(); }
  public DockerDaemonImage setDockerExecutable(java.nio.file.Path p) { return this; }
}
