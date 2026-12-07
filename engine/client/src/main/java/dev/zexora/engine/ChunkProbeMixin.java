package dev.zexora.engine;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.Identifier;
import net.minecraft.block.Blocks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.slf4j.LoggerFactory;
@Mixin(MinecraftClient.class)
public abstract class ChunkProbeMixin {
 private boolean zexora$captured;
 @Inject(method="tick",at=@At("TAIL"))
 private void zexora$capture(CallbackInfo ci){
  var client=(MinecraftClient)(Object)this;
  if(client.world==null || client.player==null){zexora$captured=false;SectionPreview.clear();WorldMeshPreview.clear();return;}
  if(zexora$captured || EngineRuntime.status()!=EngineRuntime.Status.PROBE_OK)return;
  zexora$captured=true;
  var pos=client.player.getBlockPos();
  int bx=pos.getX() & ~15, by=pos.getY() & ~15, bz=pos.getZ() & ~15;
  short[] blocks=new short[4096];
  for(int z=0;z<16;z++)for(int y=0;y<16;y++)for(int x=0;x<16;x++){
   var state=client.world.getBlockState(new BlockPos(bx+x,by+y,bz+z));
   if(state.isOf(Blocks.STONE))blocks[x+16*(y+16*z)]=1;
   else if(state.isOf(Blocks.DIRT))blocks[x+16*(y+16*z)]=2;
  }
  var world=client.world;
  java.util.concurrent.CompletableFuture.supplyAsync(()->NativeBridge.buildMesh(blocks)).whenComplete((mesh,error)->client.execute(()->{
   if(error!=null){LoggerFactory.getLogger("ZexoraEngine").warn("Native mesh export failed",error);return;}
   if(client.world==world && mesh!=null)WorldMeshPreview.submit(world,bx,by,bz,mesh);
  }));
  try {
   byte[] tiles=new byte[2048];
   System.arraycopy(TextureSource.readTile(Identifier.of("minecraft","textures/block/stone.png"),16),0,tiles,0,1024);
   System.arraycopy(TextureSource.readTile(Identifier.of("minecraft","textures/block/dirt.png"),16),0,tiles,1024,1024);
   int count=NativeBridge.meshIndexCount(blocks);
   java.util.concurrent.CompletableFuture.supplyAsync(()->NativeBridge.renderSection(blocks,tiles)).whenComplete((pixels,error)->client.execute(()->{
    if(error!=null){LoggerFactory.getLogger("ZexoraEngine").warn("Native preview failed",error);return;}
    if(client.world!=null && pixels!=null && pixels.length==262144)SectionPreview.set(pixels);
   }));
  }catch(Exception|LinkageError e){LoggerFactory.getLogger("ZexoraEngine").warn("Section experiment failed; vanilla remains active",e);}
 }
}
