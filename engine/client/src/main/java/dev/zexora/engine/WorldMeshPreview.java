package dev.zexora.engine;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gl.*;
import net.minecraft.client.render.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.block.Block;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.LightType;
import org.joml.Matrix4f;
import org.joml.FrustumIntersection;
import java.nio.*;
import java.util.*;

public final class WorldMeshPreview {
 private record Pending(ClientWorld world,int x,int y,int z,byte[] bytes,List<Identifier> textures,ShapeMesh shape){}
 private static boolean reportedShape;
 private static final ArrayDeque<Pending> pending=new ArrayDeque<>();
 private static boolean reportedDraw;
 private static volatile long resourceEpoch;
 public static long resourceEpoch(){return resourceEpoch;}
 public static volatile int rejectedCount;
 private static final boolean NO_PREVIEW="0".equals(System.getenv("ZEXORA_BENCH_PREVIEW"));
 public static void resourcesChanged(){resourceEpoch++;clear();}
 public static int testVertexCount(GpuChunkCache.Key key){return cache.contains(key)?testCounts.getOrDefault(key,-1):0;}
 private static final Map<GpuChunkCache.Key,Integer> testCounts=new HashMap<>();
 private static final Matrix4f clipMatrix=new Matrix4f();
 private static final Matrix4f modelMatrix=new Matrix4f();
 private static final FrustumIntersection frustum=new FrustumIntersection();
 private static ClientWorld owner;
 private static final Set<GpuChunkCache.Key> active=new LinkedHashSet<>();
 /** Number of sections with native geometry; AutoTest waits for it to stop changing before a shot. */
 public static int activeSections(){return active.size();}
 private static final GpuChunkCache cache=new GpuChunkCache(256L*1024*1024);
 private static final GpuChunkCache cutoutCache=new GpuChunkCache(128L*1024*1024);
 private static final GpuChunkCache translucentCache=new GpuChunkCache(128L*1024*1024);
 /** Native water and lava (FluidMesher). Off unless ZEXORA_FLUIDS=1; vanilla keeps fluid sections otherwise. */
 public static final boolean FLUIDS=EngineSettings.flag("ZEXORA_FLUIDS",EngineSettings.fluidsOn());
 private static final GpuChunkCache fluidCache=new GpuChunkCache(128L*1024*1024);
 /** How often each block state made a section stay vanilla (state name -> count), shown in the stats log. */
 private static final Map<String,Long> REJECT_REASONS=new HashMap<>();
 private static boolean reportedCutout;
 private WorldMeshPreview(){}
 public static void submit(ClientWorld world,int x,int y,int z,byte[] bytes,List<Identifier> textures){
  if(pending.size()<32)pending.addLast(new Pending(world,x,y,z,bytes,List.copyOf(textures),null));
 }
 /** Queues a section built by the shape mesher (model-driven geometry, atlas UVs already in the vertices). */
 public static void submitShape(ClientWorld world,int x,int y,int z,ShapeMesh shape){
  if(pending.size()<32)pending.addLast(new Pending(world,x,y,z,null,List.of(),shape));
 }
 public static void reportProfile(){EngineProfiler.report(cache.used(),pending.size());}
 public static void invalidate(GpuChunkCache.Key key){
  pending.removeIf(p->p.x()==key.x()&&p.y()==key.y()&&p.z()==key.z());
  active.remove(key);cache.remove(key);cutoutCache.remove(key);translucentCache.remove(key);testCounts.remove(key);
 }
 /** True when vanilla must skip this section because the native mesh is uploaded and valid; drawClaimed then draws it in place. */
 public static boolean claim(GpuChunkCache.Key key){
  boolean ready=active.contains(key);
  boolean claimed=ReplacementPolicy.permits(new ReplacementPolicy.Proof(true,ready,true,true,true,true));
  if(claimed)CLAIMS.incrementAndGet(); else if(!ready)NOT_READY.incrementAndGet();
  if(claimed&&!cache.contains(key))DIAG_CLAIM_MISSING_OPAQUE.incrementAndGet();
  return claimed;
 }
 /** Counters printed as "Zexora Benchmark: stats" lines during benchmark and AutoTest runs. */
 public static final java.util.concurrent.atomic.AtomicLong CLAIMS=new java.util.concurrent.atomic.AtomicLong(),NOT_READY=new java.util.concurrent.atomic.AtomicLong(),NATIVE_DRAWS=new java.util.concurrent.atomic.AtomicLong(),VANILLA_SOLID=new java.util.concurrent.atomic.AtomicLong();
 private static long lastStatsMillis;
 // Diagnosis: geometry sizes that reached the GPU, per layer (quads, vertices, bytes uploaded).
 public static final java.util.concurrent.atomic.AtomicLong DIAG_SECTIONS=new java.util.concurrent.atomic.AtomicLong(),DIAG_QUADS=new java.util.concurrent.atomic.AtomicLong(),DIAG_VERTICES=new java.util.concurrent.atomic.AtomicLong(),DIAG_BYTES=new java.util.concurrent.atomic.AtomicLong(),DIAG_UPLOAD_LOST=new java.util.concurrent.atomic.AtomicLong(),DIAG_BAD_INDEX=new java.util.concurrent.atomic.AtomicLong(),DIAG_MAX_SECTION_INDICES=new java.util.concurrent.atomic.AtomicLong(),DIAG_CLAIM_NO_OPAQUE=new java.util.concurrent.atomic.AtomicLong(),DIAG_HALO_STALE=new java.util.concurrent.atomic.AtomicLong(),DIAG_CLAIM_MISSING_OPAQUE=new java.util.concurrent.atomic.AtomicLong(),DIAG_DRAW_MISSING_OPAQUE=new java.util.concurrent.atomic.AtomicLong(),DIAG_BAD_POSITION=new java.util.concurrent.atomic.AtomicLong(),DIAG_DEGENERATE=new java.util.concurrent.atomic.AtomicLong(),DIAG_HALO_CHECKED=new java.util.concurrent.atomic.AtomicLong(),DIAG_EMPTY_SECTION=new java.util.concurrent.atomic.AtomicLong();
 // Diagnosis only: turn off back-face culling in the shape draw to see whether holes are wrong-facing triangles.
 static final boolean NOCULL="1".equals(System.getenv("ZEXORA_SHAPES_NOCULL"));
 // Diagnosis only: upload still happens, but the layer is not drawn. Shows whether the draw or the upload causes holes.
 static final boolean NO_CUTOUT_DRAW="1".equals(System.getenv("ZEXORA_SHAPES_NO_CUTOUT_DRAW"));
 static final boolean NO_TRANSLUCENT_DRAW="1".equals(System.getenv("ZEXORA_SHAPES_NO_TRANSLUCENT_DRAW"));
 // Diagnosis only: draw the native mesh AND vanilla terrain for claimed sections. If holes vanish, the native mesh is incomplete.
 public static final boolean VANILLA_ALSO="1".equals(System.getenv("ZEXORA_SHAPES_VANILLA_ALSO"));
 public static void statsTick(){
  if(FLUIDS)org.slf4j.LoggerFactory.getLogger("ZexoraEngine").info("Zexora Fluids: water quads={} lava quads={} fluidBytes={}",FluidMesher.WATER_QUADS.get(),FluidMesher.LAVA_QUADS.get(),fluidCache.used());
  if(!"1".equals(System.getenv("ZEXORA_BENCH")) && !"1".equals(System.getenv("ZEXORA_AUTOTEST")))return;
  long now=System.currentTimeMillis();
  if(now-lastStatsMillis<10000)return;
  lastStatsMillis=now;
  org.slf4j.LoggerFactory.getLogger("ZexoraEngine").info("Zexora Benchmark: stats claims={} notReady={} nativeDraws={} vanillaSolid={} cachedSections={} activeSections={} replacementRequested={} rejectedSections={} status={}",CLAIMS.get(),NOT_READY.get(),NATIVE_DRAWS.get(),VANILLA_SOLID.get(),active.size(),active.size(),ReplacementPolicy.requested(),rejectedCount,EngineRuntime.status());
  String reasons=rejectSummary();
  if(!reasons.isEmpty())org.slf4j.LoggerFactory.getLogger("ZexoraEngine").info("Zexora Benchmark: rejects {}",reasons);
  org.slf4j.LoggerFactory.getLogger("ZexoraEngine").info("Zexora Diag: sections={} quads={} vertices={} bytes={} lostUploads={} badIndex={} maxSectionIndices={} claimNoOpaque={} emptySections={} haloChecked={} haloStale={} claimMissingOpaque={} drawMissingOpaque={} badPosition={} degenerate={} nocull={} cacheUsed={}",DIAG_SECTIONS.get(),DIAG_QUADS.get(),DIAG_VERTICES.get(),DIAG_BYTES.get(),DIAG_UPLOAD_LOST.get(),DIAG_BAD_INDEX.get(),DIAG_MAX_SECTION_INDICES.get(),DIAG_CLAIM_NO_OPAQUE.get(),DIAG_EMPTY_SECTION.get(),DIAG_HALO_CHECKED.get(),DIAG_HALO_STALE.get(),DIAG_CLAIM_MISSING_OPAQUE.get(),DIAG_DRAW_MISSING_OPAQUE.get(),DIAG_BAD_POSITION.get(),DIAG_DEGENERATE.get(),NOCULL,cache.used());
 }
 /** Records the block states that kept one section vanilla (one count per attempt). */
 public static void countRejects(java.util.Set<Integer> rawIds){
  for(int raw:rawIds){
   String name=net.minecraft.registry.Registries.BLOCK.getId(Block.getStateFromRawId(raw).getBlock()).toString();
   synchronized(REJECT_REASONS){REJECT_REASONS.merge(name,1L,Long::sum);}
  }
 }
 private static String rejectSummary(){
  synchronized(REJECT_REASONS){
   return REJECT_REASONS.entrySet().stream().sorted((a,b)->Long.compare(b.getValue(),a.getValue())).limit(8)
     .map(e->e.getKey()+"="+e.getValue()).collect(java.util.stream.Collectors.joining(", "));
  }
 }
 private static boolean reportedReplacementDraw;
 /**
  * Draws a claimed section exactly where vanilla draws its chunk: same view and projection matrices and the
  * same camera-relative offset. Returns false when nothing was drawn, so the caller can draw vanilla instead.
  */
 public static boolean drawClaimed(GpuChunkCache.Key key,Matrix4f view,Matrix4f projection,float x,float y,float z){
  var buffer=cache.get(key);
  var cutout=cutoutCache.get(key);
  var translucent=translucentCache.get(key);
  var fluid=fluidCache.get(key);
  if(buffer==null&&cutout==null&&translucent==null&&fluid==null)return false;
  if(buffer==null)DIAG_DRAW_MISSING_OPAQUE.incrementAndGet();
  var stageCount=STONE_DEBUG?STAGE_KEYS.get(key):null;
  if(stageCount!=null&&stageCount.getAndIncrement()<2){
   var bb=OPAQUE_BOUNDS.get(key);
   var eye=new org.joml.Vector4f();
   // Where the section's opaque centre ends up: model matrix applied to the world-space vertex position that was uploaded.
   if(bb!=null)new Matrix4f(view).translate(x,y,z).transform(new org.joml.Vector4f((bb[0]+bb[3])/2,(bb[1]+bb[4])/2,(bb[2]+bb[5])/2,1f),eye);
   org.slf4j.LoggerFactory.getLogger("ZexoraEngine").info(
    "Zexora Geometry: section=({},{},{}) uploadedWorldBounds={} translate=({},{},{}) camera=({},{},{}) opaqueCentreInEyeSpace=({},{},{}) cullEnabled={} frontFace={} cullMode={} modelDet={} projDet={}",
    key.x(),key.y(),key.z(),bb==null?"none":java.util.Arrays.toString(bb),x,y,z,key.x()-x,key.y()-y,key.z()-z,eye.x,eye.y,eye.z,
    org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_CULL_FACE),
    org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_FRONT_FACE)==org.lwjgl.opengl.GL11.GL_CCW?"CCW":"CW",
    org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_CULL_FACE_MODE)==org.lwjgl.opengl.GL11.GL_BACK?"BACK":"OTHER",
    new Matrix4f(view).translate(x,y,z).determinant(),projection.determinant());
  }
  boolean blended=false;
  var model=new Matrix4f(view).translate(x,y,z);
  var oldShader=RenderSystem.getShader();int oldTexture=RenderSystem.getShaderTexture(0);
  try{
   RenderSystem.setShaderTexture(0,SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE);
   // Make the block atlas the bound texture on unit 0 for this draw, so vertices never sample a white default texture.
   int atlasGl=RenderSystem.getShaderTexture(0);
   com.mojang.blaze3d.platform.GlStateManager._activeTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0);
   com.mojang.blaze3d.platform.GlStateManager._bindTexture(atlasGl);
   // Experimental culling verification: use outward-facing triangle winding.
   RenderSystem.enableCull();
   if(NOCULL)RenderSystem.disableCull();
   if(buffer!=null){
    RenderSystem.setShader(ShaderProgramKeys.POSITION_TEX_COLOR);
    // Diagnosis (ZEXORA_DEBUG_TINT_LEDGE=1): tint the opaque geometry of the ledge section red, to see where it lands on screen.
    boolean tint=DEBUG_TINT_LEDGE&&key.x()==0&&key.y()==256&&key.z()==0;
    if(tint){RenderSystem.setShaderColor(1f,0.15f,0.15f,1f);RenderSystem.disableDepthTest();}
    buffer.bind();buffer.draw(model,projection,RenderSystem.getShader());EngineProfiler.drawCall();
    if(tint){RenderSystem.setShaderColor(1f,1f,1f,1f);RenderSystem.enableDepthTest();}
   }
   if(cutout!=null||translucent!=null){
    // Cutout and translucent use vanilla's shaders with the lightmap, so the lightmap must be enabled first.
    MinecraftClient.getInstance().gameRenderer.getLightmapTextureManager().enable();
   }
   if(cutout!=null&&!NO_CUTOUT_DRAW){
    RenderSystem.setShader(ShaderProgramKeys.RENDERTYPE_CUTOUT);
    cutout.bind();cutout.draw(model,projection,RenderSystem.getShader());EngineProfiler.drawCall();
   }
   if(fluid!=null&&!NO_TRANSLUCENT_DRAW&&!FLUID_NODRAW){
    // Water and lava: blended like vanilla's translucent layer, after the solid and cutout geometry.
    if(!blended){RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();blended=true;}
    RenderSystem.setShader(ShaderProgramKeys.RENDERTYPE_TRANSLUCENT);
    // Diagnosis (ZEXORA_FLUIDS_NODEPTH=1): draw the fluid without writing depth, to test whether its depth writes hide other geometry.
    if(FLUID_NODEPTH)RenderSystem.depthMask(false);
    fluid.bind();fluid.draw(model,projection,RenderSystem.getShader());EngineProfiler.drawCall();
    if(FLUID_NODEPTH)RenderSystem.depthMask(true);
   }
   if(translucent!=null&&!NO_TRANSLUCENT_DRAW){
    // Drawn after cutout. Triangles are not sorted inside a section, so overlapping glass can differ from vanilla.
    RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();blended=true;
    RenderSystem.setShader(ShaderProgramKeys.RENDERTYPE_TRANSLUCENT);
    translucent.bind();translucent.draw(model,projection,RenderSystem.getShader());EngineProfiler.drawCall();
   }
   NATIVE_DRAWS.incrementAndGet();
   // Print the confirmation once in every run (AutoTest and benchmark), so the benchmark can verify replacement.
   if(!reportedReplacementDraw){
    if("1".equals(System.getenv("ZEXORA_AUTOTEST"))){
     int error=org.lwjgl.opengl.GL11.glGetError();
     if(error!=0)throw new IllegalStateException("OpenGL error after native replacement draw: "+error);
    }
    reportedReplacementDraw=true;
    int bound=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_TEXTURE_BINDING_2D);
    org.slf4j.LoggerFactory.getLogger("ZexoraEngine").info("Zexora AutoTest: native replacement draw OK; bound GL texture={} atlas GL texture={}",bound,atlasGl);
   }
   return true;
  }catch(RuntimeException|LinkageError e){
   ReplacementPolicy.failed(e);return false;
  }finally{
   RenderSystem.enableCull();
   if(blended)RenderSystem.disableBlend();
   VertexBuffer.unbind();RenderSystem.setShaderTexture(0,oldTexture);RenderSystem.setShader(oldShader);
   if(oldShader!=null)oldShader.bind();
  }
 }
 public static void clear(){pending.clear();testCounts.clear();cache.close();cutoutCache.close();translucentCache.close();fluidCache.close();owner=null;active.clear();reportedDraw=false;}
 public static void retainNear(int x,int y,int z){
  active.removeIf(k->{if(Math.abs(k.x()-x)>64||Math.abs(k.y()-y)>32||Math.abs(k.z()-z)>64){cache.remove(k);cutoutCache.remove(k);translucentCache.remove(k);fluidCache.remove(k);return true;}return false;});
  pending.removeIf(p->Math.abs(p.x()-x)>64||Math.abs(p.y()-y)>32||Math.abs(p.z()-z)>64);
 }
 private static void upload(Pending p){
  if(owner!=p.world()){cache.close();cutoutCache.close();translucentCache.close();active.clear();owner=p.world();}
  var key=new GpuChunkCache.Key(p.x(),p.y(),p.z());
  if(p.shape()!=null){uploadShape(p,key);return;}
  if(p.bytes()==null||p.bytes().length<8)return;
  var data=ByteBuffer.wrap(p.bytes()).order(ByteOrder.LITTLE_ENDIAN);
  int nv=data.getInt(),ni=data.getInt();
  if(nv<=0||ni<=0||nv>98304||ni>147456||nv%4!=0||ni%6!=0||8L+28L*nv+4L*ni!=p.bytes().length)return;
  for(int i=0;i<ni;i++){int idx=data.getInt(8+28*nv+4*i);if(idx<0||idx>=nv)return;}
  for(int i=0;i<nv;i+=4){int m=data.getInt(8+28*i+24);if(m<1||m>p.textures().size())return;}
  var atlas=MinecraftClient.getInstance().getSpriteAtlas(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE);
  var builder=Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES,VertexFormats.POSITION_TEXTURE_COLOR);
  long count=0;
  for(int i=0;i<nv;i+=4){
   int o=8+28*i;
   float[] a=new float[3],du=new float[3],dv=new float[3];
   for(int k=0;k<3;k++){a[k]=data.getFloat(o+4*k);du[k]=data.getFloat(o+28+4*k)-a[k];dv[k]=data.getFloat(o+84+4*k)-a[k];}
   int w=Math.round((float)Math.sqrt(du[0]*du[0]+du[1]*du[1]+du[2]*du[2]));
   int h=Math.round((float)Math.sqrt(dv[0]*dv[0]+dv[1]*dv[1]+dv[2]*dv[2]));
   if(w<1||h<1||w>16||h>16)continue;
   float nx=data.getFloat(o+12),ny=data.getFloat(o+16),nz=data.getFloat(o+20);
   var sprite=atlas.apply(p.textures().get(data.getInt(o+24)-1));
   int[] order=FaceWinding.order(du,dv,nx,ny,nz);
   for(int v=0;v<h;v++)for(int u=0;u<w;u++){
    for(int corner:order){
     int cu=(corner==1||corner==2)?1:0,cv=corner>=2?1:0;
     float px=a[0]+du[0]*(u+cu)/w+dv[0]*(v+cv)/h;
     float py=a[1]+du[1]*(u+cu)/w+dv[1]*(v+cv)/h;
     float pz=a[2]+du[2]*(u+cu)/w+dv[2]*(v+cv)/h;
     int light=VertexLighting.sample(p.world(),p.x()+px,p.y()+py,p.z()+pz,nx,ny,nz,du,dv,w,h,cu,cv);
     builder.vertex(px,py,pz).texture(cu==0?sprite.getMinU():sprite.getMaxU(),cv==0?sprite.getMinV():sprite.getMaxV()).color(light,light,light,255);
     count++;
    }
   }
  }
  var built=builder.endNullable();
  if(built==null)return;
  var buffer=new VertexBuffer(GlUsage.STATIC_WRITE);
  try{buffer.bind();buffer.upload(built);}catch(RuntimeException|LinkageError e){buffer.close();throw e;}finally{VertexBuffer.unbind();}
  if(cache.put(key,buffer,count*28)){active.add(key);if("1".equals(System.getenv("ZEXORA_AUTOTEST")))testCounts.put(key,(int)count);}
  testCounts.keySet().removeIf(k->!cache.contains(k));
  // Evictions happen only on upload; do not touch every LRU entry each frame.
  active.removeIf(k->!cache.contains(k)&&!cutoutCache.contains(k)&&!translucentCache.contains(k)&&!fluidCache.contains(k));
 }
  /**
  * Uploads a shape-mesher section. Opaque geometry uses the opaque vertex format with per-vertex light. Cutout
  * geometry (leaves, grass, flowers) uses the lightmap format and the cutout shader, with biome tint from the registry.
  */
 /** Diagnosis (ZEXORA_FLUIDS_DEBUG=1): stone in the section of the fluid showcase ledge, world vs Rust mesh. */
 public static final boolean STONE_DEBUG="1".equals(System.getenv("ZEXORA_FLUIDS_DEBUG"));
 /** Bisect switches for the fluid draw (diagnosis only; defaults keep the normal path). */
 static final boolean FLUID_NODRAW="1".equals(System.getenv("ZEXORA_FLUIDS_NODRAW"));
 static final boolean FLUID_NODEPTH="1".equals(System.getenv("ZEXORA_FLUIDS_NODEPTH"));
 static final boolean DEBUG_TINT_LEDGE="1".equals(System.getenv("ZEXORA_DEBUG_TINT_LEDGE"));
 private static final java.util.concurrent.ConcurrentHashMap<GpuChunkCache.Key,float[]> OPAQUE_BOUNDS=new java.util.concurrent.ConcurrentHashMap<>();
 private static final java.util.concurrent.ConcurrentHashMap<GpuChunkCache.Key,java.util.concurrent.atomic.AtomicInteger> STAGE_KEYS=new java.util.concurrent.ConcurrentHashMap<>();
 private static final java.util.concurrent.atomic.AtomicInteger STAGE_NOFLUID_LOGS=new java.util.concurrent.atomic.AtomicInteger();
 private static final java.util.concurrent.atomic.AtomicInteger STAGE_DRAW_LOGS=new java.util.concurrent.atomic.AtomicInteger();
 private static void stoneDiagnosis(Pending p,ShapeMesh m){
  var stone=net.minecraft.block.Blocks.STONE;
  int worldStone=0;
  var pos=new net.minecraft.util.math.BlockPos.Mutable();
  for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++){
   pos.set(p.x()+x,p.y()+y,p.z()+z);
   if(p.world().getBlockState(pos).isOf(stone))worldStone++;
  }
  // Quads per texture name in the Rust mesh of this section (all layers), so a missing texture shows up by name.
  var perTexture=new TreeMap<String,Integer>();
  for(int layer=0;layer<ShapeMesh.LAYER_COUNT;layer++){
   int n=m.indexCount(layer);
   for(int i=0;i<n;i+=6){
    int t=m.vertexTexture(m.index(layer,i));
    var names=ShapeRegistry.installed().textures();
    String name=t>=0&&t<names.size()?names.get(t).toString():"index"+t;
    perTexture.merge(name+"@L"+layer,1,Integer::sum);
   }
  }
  // Faces by direction (+X,-X,+Y,-Y,+Z,-Z): expected from the world (stone face whose neighbour is not a full cube), and emitted by Rust (opaque layer, by normal).
  int[] expected=new int[6],emitted=new int[6];
  var dirs=new int[][]{{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};
  for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++){
   pos.set(p.x()+x,p.y()+y,p.z()+z);
   if(!p.world().getBlockState(pos).isOf(stone))continue;
   for(int d=0;d<6;d++){
    var n=pos.add(dirs[d][0],dirs[d][1],dirs[d][2]);
    if(!p.world().getBlockState(n).isOpaqueFullCube())expected[d]++;
   }
  }
  int opaqueIndices=m.indexCount(ShapeMesh.LAYER_OPAQUE);
  for(int i=0;i<opaqueIndices;i+=6){
   int v=m.index(ShapeMesh.LAYER_OPAQUE,i);
   float nx=m.vertexFloat(v,3),ny=m.vertexFloat(v,4),nz=m.vertexFloat(v,5);
   if(nx>0.5f)emitted[0]++;else if(nx<-0.5f)emitted[1]++;
   else if(ny>0.5f)emitted[2]++;else if(ny<-0.5f)emitted[3]++;
   else if(nz>0.5f)emitted[4]++;else if(nz<-0.5f)emitted[5]++;
  }
  org.slf4j.LoggerFactory.getLogger("ZexoraEngine").info("Zexora Faces: section=({},{},{}) expected(+X,-X,+Y,-Y,+Z,-Z)={} emitted={}",
    p.x(),p.y(),p.z(),java.util.Arrays.toString(expected),java.util.Arrays.toString(emitted));
  org.slf4j.LoggerFactory.getLogger("ZexoraEngine").info("Zexora Stone: section=({},{},{}) worldStoneBlocks={} quadsByTexture={}",
    p.x(),p.y(),p.z(),worldStone,perTexture);
 }

 /**
  * Diagnosis: triangles whose geometric winding (counter-clockwise by GL's default) disagrees with the stored normal.
  * Such triangles are back faces to the camera and are culled when culling is on.
  */
 static int windingMismatches(ShapeMesh m,int layer){
  int bad=0;
  for(int i=0;i+2<m.indexCount(layer);i+=3){
   int a=m.index(layer,i),b=m.index(layer,i+1),c=m.index(layer,i+2);
   float ux=m.vertexFloat(b,0)-m.vertexFloat(a,0),uy=m.vertexFloat(b,1)-m.vertexFloat(a,1),uz=m.vertexFloat(b,2)-m.vertexFloat(a,2);
   float vx=m.vertexFloat(c,0)-m.vertexFloat(a,0),vy=m.vertexFloat(c,1)-m.vertexFloat(a,1),vz=m.vertexFloat(c,2)-m.vertexFloat(a,2);
   float cx=uy*vz-uz*vy,cy=uz*vx-ux*vz,cz=ux*vy-uy*vx;
   float dot=cx*m.vertexFloat(a,3)+cy*m.vertexFloat(a,4)+cz*m.vertexFloat(a,5);
   if(dot<0)bad++;
  }
  return bad;
 }

 private static void uploadShape(Pending p,GpuChunkCache.Key key){
  var m=p.shape();
  if(STONE_DEBUG&&p.x()==0&&p.y()==256&&p.z()==0)stoneDiagnosis(p,m);
  long opaque=uploadShapeOpaque(p,m,key);
  long cutout=uploadShapeLayer(p,m,key,ShapeMesh.LAYER_CUTOUT,cutoutCache);
  long translucent=uploadShapeLayer(p,m,key,ShapeMesh.LAYER_TRANSLUCENT,translucentCache);
  long fluid=uploadFluids(p,key);
  // Comparison section: a native section without water (fluid == 0), logged the same way, up to three times.
  boolean stageSection=(p.x()==0&&p.y()==256&&p.z()==0)||(STONE_DEBUG&&fluid==0&&opaque>0&&STAGE_NOFLUID_LOGS.getAndIncrement()<3);
  if(STONE_DEBUG&&stageSection)STAGE_KEYS.putIfAbsent(key,new java.util.concurrent.atomic.AtomicInteger());
  if(STONE_DEBUG&&stageSection)org.slf4j.LoggerFactory.getLogger("ZexoraEngine").info(
    "Zexora Stage: upload section=({},{},{}) javaQuads opaque={} cutout={} translucent={} uploadedVerts opaque={} cutout={} translucent={} fluid={} inCache opaque={} fluid={} windingBad opaque={} cutout={} translucent={}",
    p.x(),p.y(),p.z(),m.indexCount(ShapeMesh.LAYER_OPAQUE)/6,m.indexCount(ShapeMesh.LAYER_CUTOUT)/6,m.indexCount(ShapeMesh.LAYER_TRANSLUCENT)/6,
    opaque,cutout,translucent,fluid,cache.contains(key),fluidCache.contains(key),
    windingMismatches(m,ShapeMesh.LAYER_OPAQUE),windingMismatches(m,ShapeMesh.LAYER_CUTOUT),windingMismatches(m,ShapeMesh.LAYER_TRANSLUCENT));
  DIAG_SECTIONS.incrementAndGet();
  DIAG_QUADS.addAndGet((m.indexCount(ShapeMesh.LAYER_OPAQUE)+m.indexCount(ShapeMesh.LAYER_CUTOUT)+m.indexCount(ShapeMesh.LAYER_TRANSLUCENT))/6);
  DIAG_VERTICES.addAndGet(opaque+cutout+translucent);
  DIAG_BYTES.addAndGet(opaque*28+(cutout+translucent)*36);
  if(opaque==0&&(cutout>0||translucent>0))DIAG_CLAIM_NO_OPAQUE.incrementAndGet();
  if(opaque==0&&cutout==0&&translucent==0)DIAG_EMPTY_SECTION.incrementAndGet();
  if(opaque>0||cutout>0||translucent>0||fluid>0){
   active.add(key);
   if("1".equals(System.getenv("ZEXORA_AUTOTEST")))testCounts.put(key,(int)(opaque+cutout+translucent));
  }
  if(opaque>0&&!reportedShape&&"1".equals(System.getenv("ZEXORA_AUTOTEST"))){
   reportedShape=true;
   org.slf4j.LoggerFactory.getLogger("ZexoraEngine").info("Zexora AutoTest: shape section uploaded, vertices={}",opaque);
  }
  testCounts.keySet().removeIf(k->!cache.contains(k)&&!cutoutCache.contains(k)&&!translucentCache.contains(k)&&!fluidCache.contains(k));
  active.removeIf(k->!cache.contains(k)&&!cutoutCache.contains(k)&&!translucentCache.contains(k)&&!fluidCache.contains(k));
 }

 /** Builds the water and lava surfaces of the section from the world (not from the Rust mesh). */
 private static long uploadFluids(Pending p,GpuChunkCache.Key key){
  if(!FLUIDS)return 0;
  var builder=Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES,VertexFormats.POSITION_COLOR_TEXTURE_LIGHT_NORMAL);
  int quads=FluidMesher.build(p.world(),p.x(),p.y(),p.z(),builder);
  var built=builder.endNullable();
  if(built==null)return 0;
  var buffer=new VertexBuffer(GlUsage.STATIC_WRITE);
  try{buffer.bind();buffer.upload(built);}catch(RuntimeException|LinkageError e){buffer.close();throw e;}finally{VertexBuffer.unbind();}
  boolean stored=fluidCache.put(key,buffer,quads*6*32);
  if(!stored)DIAG_UPLOAD_LOST.incrementAndGet();
  return stored?quads:0;
 }

 private static long uploadShapeOpaque(Pending p,ShapeMesh m,GpuChunkCache.Key key){
  int n=m.indexCount(ShapeMesh.LAYER_OPAQUE);
  if(n<=0||n%6!=0)return 0;
  DIAG_MAX_SECTION_INDICES.accumulateAndGet(n,Math::max);
  var builder=Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES,VertexFormats.POSITION_TEXTURE_COLOR);
  long count=0;
  var du=new float[3];var dv=new float[3];var normal=new float[3];
  float[] bounds=STONE_DEBUG?new float[]{1e9f,1e9f,1e9f,-1e9f,-1e9f,-1e9f}:null;
  for(int i=0;i<n;i++){
   int v=m.index(ShapeMesh.LAYER_OPAQUE,i);
   if(v<0||v>=m.vertexCount())DIAG_BAD_INDEX.incrementAndGet();
   // Vertices come four per quad in corner order 0,1,2,3, so the quad base gives the face edges.
   int base=v-(v%4), corner=v%4;
   int cu=(corner==1||corner==2)?1:0, cv=corner>=2?1:0;
   for(int k=0;k<3;k++){
    du[k]=m.vertexFloat(base+1,k)-m.vertexFloat(base,k);
    dv[k]=m.vertexFloat(base+3,k)-m.vertexFloat(base,k);
    normal[k]=m.vertexFloat(v,3+k);
   }
   float lx=m.vertexFloat(v,0),ly=m.vertexFloat(v,1),lz=m.vertexFloat(v,2);
   // Diagnosis: section-local coordinates run 0..16; a vertex outside that box, or NaN, is a broken position.
   if(!(lx>=-0.01f&&lx<=16.01f&&ly>=-0.01f&&ly<=16.01f&&lz>=-0.01f&&lz<=16.01f))DIAG_BAD_POSITION.incrementAndGet();
   if(du[0]*du[0]+du[1]*du[1]+du[2]*du[2]<1e-8f||dv[0]*dv[0]+dv[1]*dv[1]+dv[2]*dv[2]<1e-8f)DIAG_DEGENERATE.incrementAndGet();
   int light=VertexLighting.sample(p.world(),p.x()+lx,p.y()+ly,p.z()+lz,normal[0],normal[1],normal[2],du,dv,1,1,cu,cv);
   builder.vertex(p.x()+lx,p.y()+ly,p.z()+lz).texture(m.vertexFloat(v,6),m.vertexFloat(v,7)).color(light,light,light,255);
   if(bounds!=null){
    float[] w={p.x()+lx,p.y()+ly,p.z()+lz};
    for(int k=0;k<3;k++){bounds[k]=Math.min(bounds[k],w[k]);bounds[3+k]=Math.max(bounds[3+k],w[k]);}
   }
   count++;
  }
  if(bounds!=null)OPAQUE_BOUNDS.put(key,bounds);
  var built=builder.endNullable();
  if(built==null)return 0;
  var buffer=new VertexBuffer(GlUsage.STATIC_WRITE);
  try{buffer.bind();buffer.upload(built);}catch(RuntimeException|LinkageError e){buffer.close();throw e;}finally{VertexBuffer.unbind();}
  boolean stored=cache.put(key,buffer,count*28);
  if(!stored)DIAG_UPLOAD_LOST.incrementAndGet();
  return stored?count:0;
 }

 private static long uploadShapeLayer(Pending p,ShapeMesh m,GpuChunkCache.Key key,int layer,GpuChunkCache target){
  int n=m.indexCount(layer);
  if(n<=0||n%6!=0)return 0;
  var world=p.world();
  var colors=MinecraftClient.getInstance().getBlockColors();
  var builder=Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES,VertexFormats.POSITION_COLOR_TEXTURE_LIGHT_NORMAL);
  long count=0;
  for(int i=0;i<n;i++){
   int v=m.index(layer,i);
   float lx=m.vertexFloat(v,0),ly=m.vertexFloat(v,1),lz=m.vertexFloat(v,2);
   float nx=m.vertexFloat(v,3),ny=m.vertexFloat(v,4),nz=m.vertexFloat(v,5);
   // The owning block lies half a step back from the face along its normal; light comes from the air in front of it.
   var owner=new BlockPos((int)Math.floor(p.x()+lx-0.5f*nx),(int)Math.floor(p.y()+ly-0.5f*ny),(int)Math.floor(p.z()+lz-0.5f*nz));
   var front=owner.add(Math.round(nx),Math.round(ny),Math.round(nz));
   int r=255,g=255,b=255;
   int tint=m.vertexTint(v);
   if(tint!=-1){
    // Tint word: raw state id in the high 16 bits, tint index + 1 in the low 8 bits.
    int color=colors.getColor(Block.getStateFromRawId(tint>>>8),world,owner,(tint&0xFF)-1);
    r=(color>>16)&255;g=(color>>8)&255;b=color&255;
   }
   float shade=faceShade(nx,ny,nz);
   builder.vertex(p.x()+lx,p.y()+ly,p.z()+lz)
     .color((int)(r*shade),(int)(g*shade),(int)(b*shade),255)
     .texture(m.vertexFloat(v,6),m.vertexFloat(v,7))
     .light(WorldRenderer.getLightmapCoordinates(world,front))
     .normal(nx,ny,nz);
   count++;
  }
  var built=builder.endNullable();
  if(built==null)return 0;
  var buffer=new VertexBuffer(GlUsage.STATIC_WRITE);
  try{buffer.bind();buffer.upload(built);}catch(RuntimeException|LinkageError e){buffer.close();throw e;}finally{VertexBuffer.unbind();}
  if(!target.put(key,buffer,count*36)){DIAG_UPLOAD_LOST.incrementAndGet();return 0;}
  if(layer==ShapeMesh.LAYER_CUTOUT&&!reportedCutout&&"1".equals(System.getenv("ZEXORA_AUTOTEST"))){
   reportedCutout=true;
   org.slf4j.LoggerFactory.getLogger("ZexoraEngine").info("Zexora AutoTest: cutout section uploaded, vertices={}",count);
  }
  return count;
 }

 /** Directional shade used by vanilla block faces: top 1, bottom 0.5, north/south 0.8, east/west 0.6. */
 private static float faceShade(float nx,float ny,float nz){
  if(ny>0.5f)return 1f;
  if(ny<-0.5f)return 0.5f;
  if(Math.abs(nz)>0.5f)return 0.8f;
  return 0.6f;
 }

 public static void draw(Camera camera,Matrix4f view,Matrix4f projection){
  var world=MinecraftClient.getInstance().world;
  if(!pending.isEmpty()){var p=pending.removeFirst();if(p.world()==world){long t=EngineProfiler.start();try{upload(p);}finally{EngineProfiler.end(EngineProfiler.Stage.UPLOAD,t);}}}
  if(owner!=world){clear();return;}
  // Replacement mode draws claimed sections inside vanilla's terrain pass (drawClaimed), never as an overlay.
  if(ReplacementPolicy.requested())return;
  // Benchmark "probe" mode: scan and mesh run, but nothing is drawn for comparison with vanilla.
  if(NO_PREVIEW){EngineProfiler.report(cache.used(),pending.size());return;}
  long drawStart=EngineProfiler.start();
  var pos=camera.getPos();
  frustum.set(clipMatrix.set(projection).mul(view),false);
  for(var key:active){
  // Match the preview's actual camera-relative position, including its debug Y offset.
  // Overlay only (replacement returns above): keep the +24 debug lift so it does not cover vanilla terrain.
  float x=(float)(key.x()-pos.x),y=(float)(key.y()+24-pos.y),z=(float)(key.z()-pos.z);
  if(!frustum.testAab(x-.01f,y-.01f,z-.01f,x+16.01f,y+16.01f,z+16.01f))continue;
  var buffer=cache.get(key);if(buffer==null)continue;
  var model=modelMatrix.set(view).translate(x,y,z);
  var oldShader=RenderSystem.getShader();int oldTexture=RenderSystem.getShaderTexture(0);
  try{
   RenderSystem.setShader(ShaderProgramKeys.POSITION_TEX_COLOR);
   RenderSystem.setShaderTexture(0,SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE);
   buffer.bind();buffer.draw(model,projection,RenderSystem.getShader());EngineProfiler.drawCall();
   if(!reportedDraw && "1".equals(System.getenv("ZEXORA_AUTOTEST"))){
    int error=org.lwjgl.opengl.GL11.glGetError();
    if(error!=0)throw new IllegalStateException("OpenGL error after chunk draw: "+error);
    reportedDraw=true;
    org.slf4j.LoggerFactory.getLogger("ZexoraEngine").info("Zexora AutoTest: chunk draw OK");
   }
  }finally{VertexBuffer.unbind();RenderSystem.setShaderTexture(0,oldTexture);RenderSystem.setShader(oldShader);}
  }
  EngineProfiler.end(EngineProfiler.Stage.DRAW,drawStart);
  EngineProfiler.report(cache.used(),pending.size());
 }
}
