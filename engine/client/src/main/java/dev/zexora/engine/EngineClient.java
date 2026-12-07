package dev.zexora.engine;
import net.fabricmc.api.ClientModInitializer;
import org.slf4j.LoggerFactory;
public final class EngineClient implements ClientModInitializer {
 @Override public void onInitializeClient() {
  boolean ready=NativeBridge.probe();
  LoggerFactory.getLogger("ZexoraEngine").info("Native mesh probe: {}; vanilla renderer remains active",ready);
 }
}
