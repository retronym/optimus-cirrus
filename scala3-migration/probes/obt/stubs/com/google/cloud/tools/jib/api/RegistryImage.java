package com.google.cloud.tools.jib.api;
public class RegistryImage { public static RegistryImage named(String n) throws InvalidImageReferenceException { ImageReference.parse(n); return new RegistryImage(); } }
