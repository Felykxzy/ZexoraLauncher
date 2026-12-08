package dev.zexora.engine.mixin;
import dev.zexora.engine.*;
import net.minecraft.client.render.*;
import net.minecraft.client.util.ObjectAllocator;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(WorldRenderer.class)
public abstract class WorldPreviewMixin {
 @Inject(method="reload",at=@At("HEAD"),require=1)
 private void zexora$reload(CallbackInfo ci){WorldMeshPreview.resourcesChanged();}
 @Inject(method="updateBlock",at=@At("HEAD"),require=1)
 private void zexora$blockChanged(net.minecraft.world.BlockView world,net.minecraft.util.math.BlockPos pos,net.minecraft.block.BlockState oldState,net.minecraft.block.BlockState newState,int flags,CallbackInfo ci){
  if(world instanceof net.minecraft.client.world.ClientWorld clientWorld && oldState!=newState)
   SectionInvalidation.changed(clientWorld,pos.getX(),pos.getY(),pos.getZ());
 }
 @Inject(method="render",at=@At("TAIL"))
 private void zexora$draw(ObjectAllocator allocator,RenderTickCounter ticks,boolean outline,Camera camera,GameRenderer renderer,Matrix4f view,Matrix4f projection,CallbackInfo ci){
  try{WorldMeshPreview.draw(camera,view,projection);}
  catch(RuntimeException|LinkageError e){WorldMeshPreview.clear();org.slf4j.LoggerFactory.getLogger("ZexoraEngine").warn("OpenGL preview failed",e);}
 }
}
