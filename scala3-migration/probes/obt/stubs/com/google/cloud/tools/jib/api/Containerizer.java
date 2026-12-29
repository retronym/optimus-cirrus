package com.google.cloud.tools.jib.api;
public class Containerizer {
  public static Containerizer to(DockerDaemonImage i) { return new Containerizer(); }
  public static Containerizer to(TarImage i) { return new Containerizer(); }
  public static Containerizer to(RegistryImage i) { return new Containerizer(); }
}
