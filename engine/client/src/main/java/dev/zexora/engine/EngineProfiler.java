package dev.zexora.engine;
import java.util.concurrent.atomic.LongAdder;
import org.slf4j.LoggerFactory;

public final class EngineProfiler {
 public static final boolean ENABLED="1".equals(System.getenv("ZEXORA_PROFILE"));
 public enum Stage { SNAPSHOT, MESH, UPLOAD, DRAW }
 private static final LongAdder[] times=new LongAdder[Stage.values().length], counts=new LongAdder[times.length];
 private static final LongAdder calls=new LongAdder();
 private static long last=System.nanoTime();
 static { for(int i=0;i<times.length;i++){times[i]=new LongAdder();counts[i]=new LongAdder();} }
 private EngineProfiler(){}
 public static long start(){return ENABLED?System.nanoTime():0;}
 public static void end(Stage stage,long start){if(ENABLED){times[stage.ordinal()].add(System.nanoTime()-start);counts[stage.ordinal()].increment();}}
 public static void drawCall(){if(ENABLED)calls.increment();}
 public static void report(long cacheBytes,int pending){
  if(!ENABLED)return;
  long now=System.nanoTime();if(now-last<5_000_000_000L)return;last=now;
  StringBuilder s=new StringBuilder("Zexora Profile");
  for(Stage stage:Stage.values()){int i=stage.ordinal();long n=counts[i].sumThenReset(),ns=times[i].sumThenReset();s.append(" ").append(stage).append("_count=").append(n).append(" ").append(stage).append("_total_ms=").append(ns/1e6);}
  var rt=Runtime.getRuntime();
  s.append(" draw_calls=").append(calls.sumThenReset()).append(" cache_estimated_bytes=").append(cacheBytes).append(" pending=").append(pending).append(" heap_used_bytes=").append(rt.totalMemory()-rt.freeMemory());
  LoggerFactory.getLogger("ZexoraEngine").info(s.toString());
 }
}
