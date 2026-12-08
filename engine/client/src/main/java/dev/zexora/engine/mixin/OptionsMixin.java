package dev.zexora.engine.mixin;
import dev.zexora.engine.*;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.option.OptionsScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(OptionsScreen.class)
public abstract class OptionsMixin extends Screen {
 protected OptionsMixin(Text title){super(title);}
 @Inject(method="init",at=@At("TAIL"))
 private void zexora$addGraphics(CallbackInfo ci){
  addDrawableChild(ButtonWidget.builder(Text.literal("Zexora Graphics"),b->client.setScreen(new EngineScreen(this))).dimensions(4,4,110,20).build());
 }
}
