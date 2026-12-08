package dev.zexora.engine.mixin;
import dev.zexora.engine.*;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(InGameHud.class)
public abstract class PreviewHudMixin {
 @Inject(method="render",at=@At("TAIL"))
 private void zexora$preview(DrawContext context,RenderTickCounter counter,CallbackInfo ci){
  SectionPreview.draw(context);
  Benchmark.onFrame(net.minecraft.client.MinecraftClient.getInstance(),context);
 }
}
