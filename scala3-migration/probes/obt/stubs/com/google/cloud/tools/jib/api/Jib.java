package com.google.cloud.tools.jib.api;
/** Stands in for jib-core, with only what format uses. */
public class Jib {
  public static final String DOCKER_DAEMON_IMAGE_PREFIX = "docker://", REGISTRY_IMAGE_PREFIX = "registry://", TAR_IMAGE_PREFIX = "tar://";
  public static JibContainerBuilder from(DockerDaemonImage i) { return new JibContainerBuilder(); }
  public static JibContainerBuilder from(TarImage i) { return new JibContainerBuilder(); }
  public static JibContainerBuilder from(RegistryImage i) { return new JibContainerBuilder(); }
}
