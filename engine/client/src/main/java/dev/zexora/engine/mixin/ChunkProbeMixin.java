package dev.zexora.engine.mixin;
import dev.zexora.engine.*;
import net.minecraft.block.Block;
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
 // Native snow layers are OFF by default: with them on, partial-model sections lost 37-42 % of pixels in CI.
 // Those sections stay on vanilla. ZEXORA_SNOW_NATIVE=1 enables the native path for diagnosis only.
 @Unique private static final boolean SNOW_NATIVE="1".equals(System.getenv("ZEXORA_SNOW_NATIVE"));
 @Unique private static final String DIAG_STRIP=System.getenv("ZEXORA_DIAG_STRIP");
 @Unique private ClientWorld zexora$world;
 @Unique private final Set<GpuChunkCache.Key> zexora$scheduled=new HashSet<>();
 @Unique private final ExecutorService zexora$workers=Executors.newFixedThreadPool(2,r->{Thread t=new Thread(r,"Zexora mesh worker");t.setDaemon(true);return t;});
 @Unique private int zexora$inFlight;
 @Unique private final Map<GpuChunkCache.Key,short[]> zexora$snapshots=new HashMap<>();
 @Unique private final Map<GpuChunkCache.Key,Long> zexora$versions=new HashMap<>();
 @Unique private long zexora$serial;
 @Unique private int zexora$scan;
 // Sections rejected as not cube-only are remembered with a retry tick, so they are rechecked later instead of never.
 @Unique private final Map<GpuChunkCache.Key,Integer> zexora$rejected=new HashMap<>();
 @Unique private int zexora$tick;
 @Unique private int zexora$poll;
 @Unique private static final int SCAN_RADIUS=3, REJECT_TICKS=1200, NEAR_H=64, NEAR_V=32;
 @Unique private long zexora$resourceEpoch=-1;
 @Unique private static final boolean zexora$alpha3="1".equals(System.getenv("ZEXORA_ALPHA3"))||EngineSettings.nativeOn();
 // Shape mesher path (model-driven geometry). Needs the alpha3 path, which provides block-change invalidation.
 @Unique private static final boolean zexora$shapes=zexora$alpha3&&EngineSettings.flag("ZEXORA_SHAPES",EngineSettings.nativeOn());
 @Unique private boolean zexora$shapeTried;
 @Inject(method="tick",at=@At("TAIL"))
 private void zexora$capture(CallbackInfo ci){
  var client=(MinecraftClient)(Object)this;
  if(client.world!=zexora$world||zexora$resourceEpoch!=WorldMeshPreview.resourceEpoch()){zexora$resourceEpoch=WorldMeshPreview.resourceEpoch();zexora$world=client.world;zexora$scheduled.clear();zexora$snapshots.clear();zexora$versions.clear();zexora$shapeTried=false;ShapeRegistry.reset();WorldMeshPreview.clear();}
  if(client.world==null || client.player==null || EngineRuntime.status()!=EngineRuntime.Status.PROBE_OK)return;
  if(zexora$alpha3)SectionInvalidation.bind(client.world,this::zexora$invalidate);
  if(zexora$shapes&&!zexora$shapeTried){zexora$shapeTried=true;ShapeRegistry.ensureInstalled();}
  Alpha3WorldTest.tick(client);
  var pos=client.player.getBlockPos();
  int cx=pos.getX() & ~15, cy=pos.getY() & ~15, cz=pos.getZ() & ~15;
  zexora$scheduled.removeIf(k->Math.abs(k.x()-cx)>NEAR_H||Math.abs(k.z()-cz)>NEAR_H||Math.abs(k.y()-cy)>NEAR_V);
  zexora$rejected.keySet().removeIf(k->Math.abs(k.x()-cx)>NEAR_H||Math.abs(k.z()-cz)>NEAR_H||Math.abs(k.y()-cy)>NEAR_V);
  WorldMeshPreview.rejectedCount=zexora$rejected.size();
  zexora$snapshots.keySet().retainAll(zexora$scheduled);
  zexora$versions.keySet().retainAll(zexora$scheduled);
  WorldMeshPreview.retainNear(cx,cy,cz);
  WorldMeshPreview.reportProfile();
  // Polling fallback for light and ambient changes (block edits arrive as events). One section, every 40th tick:
  // a snapshot reads about 11k world values on the main thread, so checking every tick was the replacement cost.
  if(zexora$alpha3 && !zexora$snapshots.isEmpty() && zexora$poll++%40==0){
   long pollStart=EngineProfiler.start();
   var keys=new ArrayList<>(zexora$snapshots.keySet());
   keys.sort(Comparator.comparingInt(GpuChunkCache.Key::x).thenComparingInt(GpuChunkCache.Key::y).thenComparingInt(GpuChunkCache.Key::z));
   var k=keys.get(Math.floorMod(zexora$scan++,keys.size()));
   var old=zexora$snapshots.get(k);
   var now=zexora$snapshot(client.world,k);
   if(!Arrays.equals(old,now)){
    zexora$scheduled.remove(k);zexora$snapshots.remove(k);zexora$versions.remove(k);WorldMeshPreview.invalidate(k);
   }
   EngineProfiler.end(EngineProfiler.Stage.SNAPSHOT,pollStart);
  }
  if(zexora$inFlight>=2)return;
  zexora$tick++;
  int budget=3; // section reads per tick; each one scans 4096 blocks on the main thread
  // Nearest rings first; dy runs from one section above the player to two below.
  for(int radius=0;radius<=SCAN_RADIUS;radius++)for(int dz=-radius;dz<=radius;dz++)for(int dx=-radius;dx<=radius;dx++)for(int dy=1;dy>=-2;dy--){
   if(Math.max(Math.abs(dx),Math.abs(dz))!=radius)continue;
   int bx=cx+dx*16,by=cy+dy*16,bz=cz+dz*16;
   var key=new GpuChunkCache.Key(bx,by,bz);
   Integer retryAt=zexora$rejected.get(key);
   if(zexora$scheduled.contains(key)||(retryAt!=null&&zexora$tick<retryAt)||!client.world.getChunkManager().isChunkLoaded(bx>>4,bz>>4))continue;
   if(budget--<=0)return;
   if(zexora$shapes){if(zexora$scheduleShape(client,key,bx,by,bz))return;continue;}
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
   if(zexora$alpha3 && !eligible){zexora$rejected.put(key,zexora$tick+REJECT_TICKS);continue;} // vanilla for now; rechecked later
   zexora$rejected.remove(key);
   zexora$scheduled.add(key);
   long version=++zexora$serial;zexora$versions.put(key,version);
   short[] halo=zexora$alpha3?zexora$halo(client.world,key):null;
   if(zexora$alpha3)zexora$snapshots.put(key,zexora$snapshot(client.world,key));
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
 /** Returns true when a shape mesh was requested for this section; false when the section stays vanilla. */
 @Unique private boolean zexora$scheduleShape(MinecraftClient client,GpuChunkCache.Key key,int bx,int by,int bz){
  var registry=ShapeRegistry.installed();
  short[] blocks=new short[4096];
  var pos=new BlockPos.Mutable();
  var undrawable=new java.util.HashSet<Integer>();
  for(int z=0;z<16;z++)for(int y=0;y<16;y++)for(int x=0;x<16;x++){
   pos.set(bx+x,by+y,bz+z);
   var state=client.world.getBlockState(pos);
   int raw=state.isAir()?0:Block.getRawIdFromState(state);
   // Native fluids (ZEXORA_FLUIDS=1): fluid blocks are left out of the mesher and drawn by FluidMesher instead.
   boolean nativeFluid=WorldMeshPreview.FLUIDS&&!state.isAir()&&state.getBlock() instanceof net.minecraft.block.FluidBlock;
   if(nativeFluid)raw=0;
   // Non-air states need quads in the registry; any other state (fluid, block entity...) keeps the section vanilla.
   if(registry!=null&&!state.isAir()&&!nativeFluid&&!registry.isDrawable(raw))undrawable.add(raw);
   // Snow layers keep their sections on vanilla unless ZEXORA_SNOW_NATIVE=1 (see SNOW_NATIVE above).
   if(!SNOW_NATIVE&&!state.isAir()&&state.getBlock() instanceof net.minecraft.block.SnowBlock)undrawable.add(raw);
   // Diagnosis only (ZEXORA_DIAG_STRIP): remove non-cube blocks from the mesher input, keep the section native.
   if(DIAG_STRIP!=null&&registry!=null&&!state.isAir()&&registry.isDrawable(raw)&&!registry.isCube(raw)){
    var layer=net.minecraft.client.render.RenderLayers.getBlockLayer(state);
    boolean cutout=layer==net.minecraft.client.render.RenderLayer.getCutout()||layer==net.minecraft.client.render.RenderLayer.getCutoutMipped();
    if(DIAG_STRIP.equals("all")||(DIAG_STRIP.equals("cutout")&&cutout))raw=0;
   }
   blocks[x+16*(y+16*z)]=(short)raw;
  }
  boolean eligible=registry!=null&&undrawable.isEmpty();
  if(!eligible){
   WorldMeshPreview.countRejects(undrawable);
   zexora$rejected.put(key,zexora$tick+REJECT_TICKS);return false;
  }
  zexora$rejected.remove(key);
  zexora$scheduled.add(key);
  long version=++zexora$serial;zexora$versions.put(key,version);
  short[] halo=zexora$shapeHalo(client.world,key);
  zexora$snapshots.put(key,zexora$snapshot(client.world,key));
  var world=client.world;
  zexora$inFlight++;
  CompletableFuture.supplyAsync(()->ShapeMesh.parse(NativeBridge.buildShapeMesh(blocks,halo)),zexora$workers).whenComplete((mesh,error)->client.execute(()->{
   zexora$inFlight--;
   if(client.world!=world||!Objects.equals(zexora$versions.get(key),version))return;
   // Diagnosis: the neighbour data the mesh was built from must still match the world when it is uploaded.
   if(error==null&&mesh!=null){
    WorldMeshPreview.DIAG_HALO_CHECKED.incrementAndGet();
    if(!java.util.Arrays.equals(halo,zexora$shapeHalo(client.world,key)))WorldMeshPreview.DIAG_HALO_STALE.incrementAndGet();
   }
   if(error!=null||mesh==null){
    // Any native failure keeps this section on vanilla and retries only after the usual delay.
    zexora$scheduled.remove(key);zexora$versions.remove(key);zexora$snapshots.remove(key);
    zexora$rejected.put(key,zexora$tick+REJECT_TICKS);
    org.slf4j.LoggerFactory.getLogger("ZexoraEngine").warn("Zexora Shapes: section kept on vanilla",error);
    return;
   }
   WorldMeshPreview.submitShape(world,bx,by,bz,mesh);
  }));
  return true;
 }
 /** Neighbour raw state ids for the six halo planes; 0 is air or an unloaded neighbour. Layout as shapes.rs. */
 @Unique private static short[] zexora$shapeHalo(ClientWorld world,GpuChunkCache.Key k){
  short[] halo=new short[1536];
  for(int d=0;d<3;d++)for(int side=0;side<2;side++)for(int j=0;j<16;j++)for(int i=0;i<16;i++){
   int[] p={k.x(),k.y(),k.z()};p[d]+=side==0?-1:16;p[(d+1)%3]+=i;p[(d+2)%3]+=j;
   if(!world.getChunkManager().isChunkLoaded(p[0]>>4,p[2]>>4))continue;
   var state=world.getBlockState(new BlockPos(p[0],p[1],p[2]));
   halo[(2*d+side)*256+i+16*j]=(short)(state.isAir()?0:Block.getRawIdFromState(state));
  }
  return halo;
 }
 @Unique private void zexora$invalidate(GpuChunkCache.Key key){
  zexora$scheduled.remove(key);zexora$snapshots.remove(key);zexora$versions.remove(key);
  zexora$rejected.remove(key); // a block changed here, so its cube-only status must be checked again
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
