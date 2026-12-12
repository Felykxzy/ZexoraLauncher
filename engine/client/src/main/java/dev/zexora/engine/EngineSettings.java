package dev.zexora.engine;
import java.nio.file.*;
import java.io.*;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;
public record EngineSettings(Preset preset, Mode mode, boolean probe) {
 public enum Preset {
 PERFORMANCE(8,256), BALANCED(12,512), QUALITY(20,1024);
 public final int distance, budgetMiB;
 Preset(int distance,int budgetMiB){this.distance=distance;this.budgetMiB=budgetMiB;}
 }
 /**
  * VANILLA: the game's own renderer. NATIVE: native terrain with partial models, cutout and translucent layers
  * (the configuration that passes the screenshot gates). EXPERIMENTAL: NATIVE plus native water and lava, which
  * stays experimental until its checks pass.
  */
 public enum Mode { VANILLA, NATIVE, EXPERIMENTAL;
  public Mode next(){return values()[(ordinal()+1)%values().length];}
 }
 public EngineSettings(Preset preset, Mode mode) {this(preset, mode, mode != Mode.VANILLA);}
 /** The native probe (loads the native library and checks it) runs in every mode except Vanilla. */
 public boolean experimental(){return probe;}
 public boolean nativeReplace(){return mode!=Mode.VANILLA;}
 private static Path path(){return FabricLoader.getInstance().getConfigDir().resolve("zexora-engine.properties");}
 public static EngineSettings load(){
  Properties p=new Properties();
  try(var in=Files.newInputStream(path())){
   p.load(in);
   Preset preset=Preset.valueOf(p.getProperty("preset","BALANCED"));
   // Files written before modes existed (CI and the benchmark write them) have only the probe and terrain switches.
   if(p.containsKey("mode")) {
    Mode mode=Mode.valueOf(p.getProperty("mode"));
    return new EngineSettings(preset,mode,mode!=Mode.VANILLA);
   }
   boolean probe=Boolean.parseBoolean(p.getProperty("experimental","false"));
   Mode mode=Boolean.parseBoolean(p.getProperty("nativeReplace","false"))?Mode.NATIVE:Mode.VANILLA;
   return new EngineSettings(preset,mode,probe);
  }
  catch(IOException|IllegalArgumentException e){return new EngineSettings(Preset.BALANCED,Mode.VANILLA);}
 }
 private static volatile Mode startupMode;
 /**
  * Mode used by this session, read once. ZEXORA_MODE (VANILLA, NATIVE or EXPERIMENTAL) overrides the saved setting,
  * for tests. Changing the mode in the menu takes effect after a restart.
  */
 public static Mode activeMode(){
  Mode m=startupMode;
  if(m==null){
   String env=System.getenv("ZEXORA_MODE");
   try{m=env!=null?Mode.valueOf(env):load().mode();}catch(IllegalArgumentException e){m=Mode.VANILLA;}
   startupMode=m;
  }
  return m;
 }
 public static boolean nativeOn(){return activeMode()!=Mode.VANILLA;}
 public static boolean fluidsOn(){return activeMode()==Mode.EXPERIMENTAL;}
 /** Per-switch value: an environment variable set to 1 or 0 wins (tests), otherwise the mode decides. */
 public static boolean flag(String env,boolean modeDefault){
  String v=System.getenv(env);
  return v==null?modeDefault:"1".equals(v);
 }
 public void save() throws IOException {
  Path target=path();Files.createDirectories(target.getParent());
  Path temp=Files.createTempFile(target.getParent(),"zexora-",".tmp");
  try {
   Properties p=new Properties();p.setProperty("preset",preset.name());p.setProperty("mode",mode.name());
   try(var out=Files.newOutputStream(temp)){p.store(out,"Zexora Engine");}
   try{Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
   catch(AtomicMoveNotSupportedException e){Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING);}
  } finally {Files.deleteIfExists(temp);}
 }
}
