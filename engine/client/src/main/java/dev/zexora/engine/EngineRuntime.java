package dev.zexora.engine;
public final class EngineRuntime {
 public enum Status { DISABLED, PROBE_OK, FALLBACK }
 private static Status status=Status.DISABLED;
 public static Status initialize(EngineSettings settings){
  status=!settings.experimental()?Status.DISABLED:NativeBridge.probe()?Status.PROBE_OK:Status.FALLBACK;
  return status;
 }
 public static Status status(){return status;}
 public static boolean nativeRenderingActive(){return false;}
}
