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
   else if(state.isOf(Blocks.COBBLESTONE))blocks[x+16*(y+16*z)]=3;
   else if(state.isOf(Blocks.GRANITE))blocks[x+16*(y+16*z)]=4;
   else if(state.isOf(Blocks.DIORITE))blocks[x+16*(y+16*z)]=5;
   else if(state.isOf(Blocks.ANDESITE))blocks[x+16*(y+16*z)]=6;
   else if(state.isOf(Blocks.DEEPSLATE))blocks[x+16*(y+16*z)]=7;
   else if(state.isOf(Blocks.COBBLED_DEEPSLATE))blocks[x+16*(y+16*z)]=8;
   else if(state.isOf(Blocks.SAND))blocks[x+16*(y+16*z)]=9;
   else if(state.isOf(Blocks.RED_SAND))blocks[x+16*(y+16*z)]=10;
   else if(state.isOf(Blocks.GRAVEL))blocks[x+16*(y+16*z)]=11;
   else if(state.isOf(Blocks.OAK_PLANKS))blocks[x+16*(y+16*z)]=12;
   else if(state.isOf(Blocks.SPRUCE_PLANKS))blocks[x+16*(y+16*z)]=13;
   else if(state.isOf(Blocks.BIRCH_PLANKS))blocks[x+16*(y+16*z)]=14;
   else if(state.isOf(Blocks.BRICKS))blocks[x+16*(y+16*z)]=15;
   else if(state.isOf(Blocks.STONE_BRICKS))blocks[x+16*(y+16*z)]=16;
   else if(state.isOf(Blocks.NETHERRACK))blocks[x+16*(y+16*z)]=17;
   else if(state.isOf(Blocks.END_STONE))blocks[x+16*(y+16*z)]=18;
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
   short[] legacy=blocks.clone();
   for(int i=0;i<legacy.length;i++)if(legacy[i]>2)legacy[i]=0;
   java.util.concurrent.CompletableFuture.supplyAsync(()->NativeBridge.renderSection(legacy,tiles)).whenComplete((pixels,error)->client.execute(()->{
    if(error!=null){LoggerFactory.getLogger("ZexoraEngine").warn("Native preview failed",error);return;}
    if(client.world!=null && pixels!=null && pixels.length==262144)SectionPreview.set(pixels);
   }));
  }catch(Exception|LinkageError e){LoggerFactory.getLogger("ZexoraEngine").warn("Section experiment failed; vanilla remains active",e);}
 }
}
