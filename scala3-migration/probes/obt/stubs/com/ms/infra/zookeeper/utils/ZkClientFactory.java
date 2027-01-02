package com.ms.infra.zookeeper.utils;

/** Not in the export: only what the DHT client refers to. */
public class ZkClientFactory {
  public static ZkClientFactory create() {
    throw new UnsupportedOperationException();
  }

  public ZkClientFactory watcher(org.apache.zookeeper.Watcher watcher) {
    return this;
  }

  public ZkClientFactory sessionTimeout(int timeout) {
    return this;
  }

  public org.apache.zookeeper.ZooKeeper newZooKeeper(ConnectionInfo info) {
    throw new UnsupportedOperationException();
  }
}
