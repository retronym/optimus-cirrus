package msjava.tools.util; public class MSProcess { public static long getPID() { return ProcessHandle.current().pid(); } }
