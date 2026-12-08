package dev.zexora.engine.mixin;
import dev.zexora.engine.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.*;
import java.util.concurrent.*;
@Mixin(MinecraftClient.class)
public abstract class ChunkProbeMixin {
 @Unique private ClientWorld zexora$world;
 @Unique private final Set<GpuChunkCache.Key> zexora$scheduled=new HashSet<>();
 @Unique private final ExecutorService zexora$workers=Executors.newFixedThreadPool(2,r->{Thread t=new Thread(r,"Zexora mesh worker");t.setDaemon(true);return t;});
 @Unique private int zexora$inFlight;
 @Inject(method="tick",at=@At("TAIL"))
 private void zexora$capture(CallbackInfo ci){
  var client=(MinecraftClient)(Object)this;
  if(client.world!=zexora$world){zexora$world=client.world;zexora$scheduled.clear();WorldMeshPreview.clear();}
  if(client.world==null || client.player==null || EngineRuntime.status()!=EngineRuntime.Status.PROBE_OK)return;
  var pos=client.player.getBlockPos();
  int cx=pos.getX() & ~15, cy=pos.getY() & ~15, cz=pos.getZ() & ~15;
  zexora$scheduled.removeIf(k->Math.abs(k.x()-cx)>32||Math.abs(k.z()-cz)>32||Math.abs(k.y()-cy)>16);
  WorldMeshPreview.retainNear(cx,cy,cz);
  if(zexora$inFlight>=2)return;
  for(int radius=0;radius<=1;radius++)for(int dz=-radius;dz<=radius;dz++)for(int dx=-radius;dx<=radius;dx++)for(int dy=0;dy>=-1;dy--){
   int bx=cx+dx*16,by=cy+dy*16,bz=cz+dz*16;
   var key=new GpuChunkCache.Key(bx,by,bz);
   if(zexora$scheduled.contains(key)||!client.world.getChunkManager().isChunkLoaded(bx>>4,bz>>4))continue;
   zexora$scheduled.add(key);
   long snapshotStart=EngineProfiler.start();
   short[] blocks=new short[4096];var palette=new BlockPalette();
   boolean eligible=true;
   for(int z=0;z<16;z++)for(int y=0;y<16;y++)for(int x=0;x<16;x++){
    var p=new BlockPos(bx+x,by+y,bz+z);
    var state=client.world.getBlockState(p);
    if(!SectionEligibility.supports(state))eligible=false;
    short material=palette.encode(state,client.world,p);
    if(!state.isAir() && material==0)eligible=false;
    blocks[x+16*(y+16*z)]=material;
   }
   EngineProfiler.end(EngineProfiler.Stage.SNAPSHOT,snapshotStart);
   if("1".equals(System.getenv("ZEXORA_ALPHA3")) && !eligible)return;
   var world=client.world;var textures=List.copyOf(palette.textures());
   zexora$inFlight++;
   CompletableFuture.supplyAsync(()->{long t=EngineProfiler.start();try{return NativeBridge.buildMesh(blocks);}finally{EngineProfiler.end(EngineProfiler.Stage.MESH,t);}},zexora$workers).whenComplete((mesh,error)->client.execute(()->{
    zexora$inFlight--;
    if(client.world!=world||!zexora$scheduled.contains(key))return;
    if(error!=null){org.slf4j.LoggerFactory.getLogger("ZexoraEngine").warn("Native mesh export failed",error);return;}
    if(mesh!=null)WorldMeshPreview.submit(world,bx,by,bz,mesh,textures);
   }));
   return;
  }
 }
}
