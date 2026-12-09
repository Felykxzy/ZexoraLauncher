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
 @Unique private final Map<GpuChunkCache.Key,short[]> zexora$snapshots=new HashMap<>();
 @Unique private final Map<GpuChunkCache.Key,Long> zexora$versions=new HashMap<>();
 @Unique private long zexora$serial;
 @Unique private int zexora$scan;
 @Unique private long zexora$resourceEpoch=-1;
 @Unique private static final boolean zexora$alpha3="1".equals(System.getenv("ZEXORA_ALPHA3"));
 @Inject(method="tick",at=@At("TAIL"))
 private void zexora$capture(CallbackInfo ci){
  var client=(MinecraftClient)(Object)this;
  if(client.world!=zexora$world||zexora$resourceEpoch!=WorldMeshPreview.resourceEpoch()){zexora$resourceEpoch=WorldMeshPreview.resourceEpoch();zexora$world=client.world;zexora$scheduled.clear();zexora$snapshots.clear();zexora$versions.clear();WorldMeshPreview.clear();}
  if(client.world==null || client.player==null || EngineRuntime.status()!=EngineRuntime.Status.PROBE_OK)return;
  if(zexora$alpha3)SectionInvalidation.bind(client.world,this::zexora$invalidate);
  Alpha3WorldTest.tick(client);
  var pos=client.player.getBlockPos();
  int cx=pos.getX() & ~15, cy=pos.getY() & ~15, cz=pos.getZ() & ~15;
  zexora$scheduled.removeIf(k->Math.abs(k.x()-cx)>32||Math.abs(k.z()-cz)>32||Math.abs(k.y()-cy)>16);
  zexora$snapshots.keySet().retainAll(zexora$scheduled);
  zexora$versions.keySet().retainAll(zexora$scheduled);
  WorldMeshPreview.retainNear(cx,cy,cz);
  if(zexora$alpha3 && !zexora$snapshots.isEmpty()){
   var keys=new ArrayList<>(zexora$snapshots.keySet());
   keys.sort(Comparator.comparingInt(GpuChunkCache.Key::x).thenComparingInt(GpuChunkCache.Key::y).thenComparingInt(GpuChunkCache.Key::z));
   var k=keys.get(Math.floorMod(zexora$scan++,keys.size()));
   var old=zexora$snapshots.get(k);
   var now=zexora$snapshot(client.world,k);
   if(!Arrays.equals(old,now)){
    zexora$scheduled.remove(k);zexora$snapshots.remove(k);zexora$versions.remove(k);WorldMeshPreview.invalidate(k);
   }
  }
  if(zexora$inFlight>=2)return;
  for(int radius=0;radius<=1;radius++)for(int dz=-radius;dz<=radius;dz++)for(int dx=-radius;dx<=radius;dx++)for(int dy=0;dy>=-1;dy--){
   int bx=cx+dx*16,by=cy+dy*16,bz=cz+dz*16;
   var key=new GpuChunkCache.Key(bx,by,bz);
   if(zexora$scheduled.contains(key)||!client.world.getChunkManager().isChunkLoaded(bx>>4,bz>>4))continue;
   zexora$scheduled.add(key);
   long version=++zexora$serial;zexora$versions.put(key,version);
   short[] halo=zexora$alpha3?zexora$halo(client.world,key):null;
   if(zexora$alpha3)zexora$snapshots.put(key,zexora$snapshot(client.world,key));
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
   if(zexora$alpha3 && !eligible)continue; // skip this section only; the other neighbours still get their turn
   var world=client.world;var textures=List.copyOf(palette.textures());
   zexora$inFlight++;
   CompletableFuture.supplyAsync(()->{long t=EngineProfiler.start();try{return zexora$alpha3?NativeBridge.buildMeshWithNeighbors(blocks,halo):NativeBridge.buildMesh(blocks);}finally{EngineProfiler.end(EngineProfiler.Stage.MESH,t);}},zexora$workers).whenComplete((mesh,error)->client.execute(()->{
    zexora$inFlight--;
    if(client.world!=world||!Objects.equals(zexora$versions.get(key),version))return;
    if(error!=null || mesh==null){zexora$scheduled.remove(key);zexora$versions.remove(key);zexora$snapshots.remove(key);org.slf4j.LoggerFactory.getLogger("ZexoraEngine").warn("Native mesh export failed",error);return;}
    if(mesh!=null)WorldMeshPreview.submit(world,bx,by,bz,mesh,textures);
   }));
   return;
  }
 }
 @Unique private void zexora$invalidate(GpuChunkCache.Key key){
  zexora$scheduled.remove(key);zexora$snapshots.remove(key);zexora$versions.remove(key);
  WorldMeshPreview.invalidate(key);
 }
 @Unique private static short[] zexora$halo(ClientWorld world,GpuChunkCache.Key k){
  short[] halo=new short[1536];
  for(int d=0;d<3;d++)for(int side=0;side<2;side++)for(int j=0;j<16;j++)for(int i=0;i<16;i++){
   int[] p={k.x(),k.y(),k.z()};p[d]+=side==0?-1:16;p[(d+1)%3]+=i;p[(d+2)%3]+=j;
   if(!world.getChunkManager().isChunkLoaded(p[0]>>4,p[2]>>4))continue;
   var state=world.getBlockState(new BlockPos(p[0],p[1],p[2]));
   if(state.isOpaqueFullCube() && SectionEligibility.supports(state))halo[(2*d+side)*256+i+16*j]=1;
  }
  return halo;
 }
 @Unique private static short[] zexora$snapshot(ClientWorld world,GpuChunkCache.Key k){
  if(!world.getChunkManager().isChunkLoaded(k.x()>>4,k.z()>>4))return null;
  short[] result=new short[5632+5832+1];
  var pos=new BlockPos.Mutable();
  for(int z=0;z<16;z++)for(int y=0;y<16;y++)for(int x=0;x<16;x++){
   pos.set(k.x()+x,k.y()+y,k.z()+z);
   result[x+16*(y+16*z)]=(short)net.minecraft.block.Block.getRawIdFromState(world.getBlockState(pos));
  }
  System.arraycopy(zexora$halo(world,k),0,result,4096,1536);
  result[result.length-1]=(short)world.getAmbientDarkness();
  int index=5632;
  for(int z=-1;z<=16;z++)for(int y=-1;y<=16;y++)for(int x=-1;x<=16;x++){
   pos.set(k.x()+x,k.y()+y,k.z()+z);
   if(!world.getChunkManager().isChunkLoaded(pos.getX()>>4,pos.getZ()>>4)){result[index++]=-1;continue;}
   int sky=world.getLightLevel(net.minecraft.world.LightType.SKY,pos);
   int block=world.getLightLevel(net.minecraft.world.LightType.BLOCK,pos);
   result[index++]=(short)(sky|(block<<4)|(world.getBlockState(pos).isOpaqueFullCube()?256:0));
  }
  return result;
 }
}
