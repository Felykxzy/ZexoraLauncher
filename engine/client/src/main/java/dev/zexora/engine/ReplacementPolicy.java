package dev.zexora.engine;

/** Replacement is opt-in and requires proof for every section, not merely a successful JNI probe. */
public final class ReplacementPolicy {
 public static final boolean REQUESTED="1".equals(System.getenv("ZEXORA_NATIVE_REPLACEMENT"));
 private static boolean failed;
 private ReplacementPolicy(){}
 public record Proof(boolean eligible,boolean bufferReady,boolean neighborsReady,
                     boolean lightingReady,boolean modelsReady,boolean fresh){}
 public static boolean permits(Proof p){
  return REQUESTED && !failed && EngineRuntime.status()==EngineRuntime.Status.PROBE_OK
      && p!=null && SectionEligibility.replacementReady(p.eligible(),p.bufferReady(),
          p.neighborsReady(),p.lightingReady(),p.modelsReady(),p.fresh());
 }
 /** Caller must supply a native draw that restores render state even on failure.
  * Vanilla draw remains available in the same render pass. */
 public static void drawOrFallback(Proof proof,Runnable nativeDraw,Runnable vanillaDraw){
  if(permits(proof)){
   try{nativeDraw.run();return;}
   catch(RuntimeException|LinkageError error){
    failed=true;
    org.slf4j.LoggerFactory.getLogger("ZexoraEngine").warn("Native replacement disabled; falling back to vanilla",error);
   }
  }
  vanillaDraw.run();
 }
}
