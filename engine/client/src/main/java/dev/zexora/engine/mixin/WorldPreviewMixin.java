package dev.zexora.engine.mixin;
import dev.zexora.engine.*;
import net.minecraft.client.render.*;
import net.minecraft.client.util.ObjectAllocator;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.render.chunk.ChunkBuilder;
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
 // Arguments of the current renderLayer call: the same matrices and camera offset vanilla uses for its chunks.
 private double zexora$camX,zexora$camY,zexora$camZ;
 private Matrix4f zexora$view,zexora$projection;
 private GpuChunkCache.Key zexora$key;
 private boolean zexora$skipCurrent;
 private boolean zexora$solid;
 @Inject(method="renderLayer",at=@At("HEAD"),require=1)
 private void zexora$layerStart(net.minecraft.client.render.RenderLayer layer,double x,double y,double z,Matrix4f view,Matrix4f projection,CallbackInfo ci){
  zexora$camX=x;zexora$camY=y;zexora$camZ=z;zexora$view=view;zexora$projection=projection;
 }
 @Redirect(method="renderLayer",at=@At(value="INVOKE",target="Lnet/minecraft/client/render/chunk/ChunkBuilder$BuiltChunk;getBuffer(Lnet/minecraft/client/render/RenderLayer;)Lnet/minecraft/client/gl/VertexBuffer;"))
 private VertexBuffer zexora$buffer(ChunkBuilder.BuiltChunk chunk,net.minecraft.client.render.RenderLayer layer){
  zexora$key=new GpuChunkCache.Key(chunk.getOrigin().getX(),chunk.getOrigin().getY(),chunk.getOrigin().getZ());
  zexora$solid=layer==net.minecraft.client.render.RenderLayer.getSolid();
  zexora$skipCurrent=zexora$solid && WorldMeshPreview.claim(zexora$key);
  if(zexora$solid)WorldMeshPreview.statsTick();
  return chunk.getBuffer(layer);
 }
 @Redirect(method="renderLayer",at=@At(value="INVOKE",target="Lnet/minecraft/client/gl/VertexBuffer;draw()V"))
 private void zexora$draw(VertexBuffer buffer){
  if(zexora$skipCurrent){
   var key=zexora$key;
   // Draw the native mesh in vanilla's place; if that fails, fall back to vanilla's own buffer.
   long drawStart=EngineProfiler.start();
   boolean drawn=WorldMeshPreview.drawClaimed(key,zexora$view,zexora$projection,(float)(key.x()-zexora$camX),(float)(key.y()-zexora$camY),(float)(key.z()-zexora$camZ));
   EngineProfiler.end(EngineProfiler.Stage.DRAW,drawStart);
   if(drawn&&!WorldMeshPreview.VANILLA_ALSO)return;
   buffer.bind(); // our draw rebinds its own buffer, so restore vanilla's before falling back
  }
  if(zexora$solid)WorldMeshPreview.VANILLA_SOLID.incrementAndGet();
  buffer.draw();
 }
 @Inject(method="render",at=@At("TAIL"))
 private void zexora$draw(ObjectAllocator allocator,RenderTickCounter ticks,boolean outline,Camera camera,GameRenderer renderer,Matrix4f view,Matrix4f projection,CallbackInfo ci){
  try{WorldMeshPreview.draw(camera,view,projection);}
  catch(RuntimeException|LinkageError e){WorldMeshPreview.clear();org.slf4j.LoggerFactory.getLogger("ZexoraEngine").warn("OpenGL preview failed",e);}
 }
}
