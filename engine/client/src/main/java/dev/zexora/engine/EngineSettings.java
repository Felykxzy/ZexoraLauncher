package dev.zexora.engine;
import java.nio.file.*;
import java.io.*;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;
public record EngineSettings(Preset preset, boolean experimental, boolean nativeReplace) {
 public enum Preset {
 PERFORMANCE(8,256), BALANCED(12,512), QUALITY(20,1024);
 public final int distance, budgetMiB;
 Preset(int distance,int budgetMiB){this.distance=distance;this.budgetMiB=budgetMiB;}
 }
 private static Path path(){return FabricLoader.getInstance().getConfigDir().resolve("zexora-engine.properties");}
 public static EngineSettings load(){
  Properties p=new Properties();
  try(var in=Files.newInputStream(path())){p.load(in);return new EngineSettings(Preset.valueOf(p.getProperty("preset","BALANCED")),Boolean.parseBoolean(p.getProperty("experimental","false")),Boolean.parseBoolean(p.getProperty("nativeReplace","false")));}
  catch(IOException|IllegalArgumentException e){return new EngineSettings(Preset.BALANCED,false,false);}
 }
 public void save() throws IOException {
  Path target=path();Files.createDirectories(target.getParent());
  Path temp=Files.createTempFile(target.getParent(),"zexora-",".tmp");
  try {
   Properties p=new Properties();p.setProperty("preset",preset.name());p.setProperty("experimental",Boolean.toString(experimental));p.setProperty("nativeReplace",Boolean.toString(nativeReplace));
   try(var out=Files.newOutputStream(temp)){p.store(out,"Zexora Engine");}
   try{Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
   catch(AtomicMoveNotSupportedException e){Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING);}
  } finally {Files.deleteIfExists(temp);}
 }
}
