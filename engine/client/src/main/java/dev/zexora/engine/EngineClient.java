package dev.zexora.engine;
import net.fabricmc.api.ClientModInitializer;
import org.slf4j.LoggerFactory;
public final class EngineClient implements ClientModInitializer {
 @Override public void onInitializeClient() {
  var ready=EngineRuntime.initialize(EngineSettings.load());
  if(ready==EngineRuntime.Status.PROBE_OK)Alpha3Test.run();
  net.fabricmc.fabric.api.resource.ResourceManagerHelper.get(net.minecraft.resource.ResourceType.CLIENT_RESOURCES).registerReloadListener(new net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener(){
   public net.minecraft.util.Identifier getFabricId(){return net.minecraft.util.Identifier.of("zexora","mesh_cache");}
   public void reload(net.minecraft.resource.ResourceManager manager){WorldMeshPreview.resourcesChanged();}
  });
  AutoTest.startWatchdog();
  LoggerFactory.getLogger("ZexoraEngine").info("Native mesh probe: {}; vanilla renderer remains active",ready);
 }
}
