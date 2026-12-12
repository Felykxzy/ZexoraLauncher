package dev.zexora.engine;
import net.fabricmc.api.ClientModInitializer;
import org.slf4j.LoggerFactory;
public final class EngineClient implements ClientModInitializer {
 @Override public void onInitializeClient() {
  var settings=EngineSettings.load();
  ReplacementPolicy.configure(settings.nativeReplace());
  var ready=EngineRuntime.initialize(settings);
  if(ready==EngineRuntime.Status.PROBE_OK)Alpha3Test.run();
  AutoTest.startWatchdog();
  LoggerFactory.getLogger("ZexoraEngine").info("Native mesh probe: {}; vanilla renderer remains active",ready);
 }
}
