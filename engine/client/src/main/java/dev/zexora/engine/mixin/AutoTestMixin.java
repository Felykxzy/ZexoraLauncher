package dev.zexora.engine.mixin;
import dev.zexora.engine.AutoTest;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(Screen.class)
public abstract class AutoTestMixin {
 @Inject(method="render",at=@At("TAIL"))
 private void zexora$autotest(DrawContext context,int mouseX,int mouseY,float delta,CallbackInfo ci){
  AutoTest.onScreen((Screen)(Object)this);
 }
}
