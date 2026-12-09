package dev.zexora.engine;

/** Replacement is opt-in and requires proof for every section, not merely a successful JNI probe. */
public final class ReplacementPolicy {
 private static final boolean FROM_ENVIRONMENT="1".equals(System.getenv("ZEXORA_NATIVE_REPLACEMENT"));
 private static volatile boolean fromSettings;
 private static final Gate gate=new Gate();
 static final class Gate {
  private volatile boolean failed;
  boolean permits(boolean enabled,Proof p){return enabled&&!failed&&p!=null&&SectionEligibility.replacementReady(p.eligible(),p.bufferReady(),p.neighborsReady(),p.lightingReady(),p.modelsReady(),p.fresh());}
  void draw(boolean enabled,Proof p,Runnable nativeDraw,Runnable vanillaDraw){
   if(permits(enabled,p)){try{nativeDraw.run();return;}catch(RuntimeException|LinkageError e){fail(e);}}
   vanillaDraw.run();
  }
  void fail(Throwable e){failed=true;org.slf4j.LoggerFactory.getLogger("ZexoraEngine").warn("Native replacement disabled",e);}
 }
 private ReplacementPolicy(){}
 public record Proof(boolean eligible,boolean bufferReady,boolean neighborsReady,
                     boolean lightingReady,boolean modelsReady,boolean fresh){}
 /** Called once at startup with the saved setting; a change in the menu takes effect after restart. */
 public static void configure(boolean enabledInSettings){fromSettings=enabledInSettings;}
 /** True when the user asked for replacement, either in the menu or with the environment variable. */
 public static boolean requested(){return FROM_ENVIRONMENT||fromSettings;}
 public static boolean permits(Proof p){return gate.permits(requested()&&EngineRuntime.status()==EngineRuntime.Status.PROBE_OK,p);}
 public static void drawOrFallback(Proof proof,Runnable nativeDraw,Runnable vanillaDraw){
  gate.draw(requested()&&EngineRuntime.status()==EngineRuntime.Status.PROBE_OK,proof,nativeDraw,vanillaDraw);
 }
 /** Turns replacement off for the rest of the session after a native draw failed; vanilla takes over. */
 public static void failed(Throwable e){gate.fail(e);}
}
