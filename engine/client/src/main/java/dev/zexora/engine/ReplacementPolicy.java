package dev.zexora.engine;

/** Replacement is opt-in and requires proof for every section, not merely a successful JNI probe. */
public final class ReplacementPolicy {
 public static final boolean REQUESTED="1".equals(System.getenv("ZEXORA_NATIVE_REPLACEMENT"));
 private static final Gate gate=new Gate();
 static final class Gate {
  private boolean failed;
  boolean permits(boolean enabled,Proof p){return enabled&&!failed&&p!=null&&SectionEligibility.replacementReady(p.eligible(),p.bufferReady(),p.neighborsReady(),p.lightingReady(),p.modelsReady(),p.fresh());}
  void draw(boolean enabled,Proof p,Runnable nativeDraw,Runnable vanillaDraw){
   if(permits(enabled,p)){try{nativeDraw.run();return;}catch(RuntimeException|LinkageError e){failed=true;org.slf4j.LoggerFactory.getLogger("ZexoraEngine").warn("Native replacement disabled",e);}}
   vanillaDraw.run();
  }
 }
 private ReplacementPolicy(){}
 public record Proof(boolean eligible,boolean bufferReady,boolean neighborsReady,
                     boolean lightingReady,boolean modelsReady,boolean fresh){}
 public static boolean permits(Proof p){return gate.permits(REQUESTED&&EngineRuntime.status()==EngineRuntime.Status.PROBE_OK,p);}
 public static void drawOrFallback(Proof proof,Runnable nativeDraw,Runnable vanillaDraw){
  gate.draw(REQUESTED&&EngineRuntime.status()==EngineRuntime.Status.PROBE_OK,proof,nativeDraw,vanillaDraw);
 }
}
