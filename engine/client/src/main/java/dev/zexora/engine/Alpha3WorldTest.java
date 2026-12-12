package dev.zexora.engine;
import net.minecraft.client.MinecraftClient;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import org.slf4j.LoggerFactory;
public final class Alpha3WorldTest {
 private static final boolean ON=!"1".equals(System.getenv("ZEXORA_BENCH"))&&"1".equals(System.getenv("ZEXORA_ALPHA3"))&&"1".equals(System.getenv("ZEXORA_AUTOTEST"));
 private static int phase,ticks;
 private static GpuChunkCache.Key a,b;
 private static BlockPos left,right;
 private Alpha3WorldTest(){}
 public static void tick(MinecraftClient mc){
  if(!ON||phase==4||mc.world==null||mc.player==null||mc.getServer()==null)return;
  if(++ticks>2400)throw new IllegalStateException("Alpha3 world test timeout phase "+phase);
  if(phase==0){
   if(ticks<100)return;
   var pos=mc.player.getBlockPos();
   int x=pos.getX()&~15,y=(pos.getY()&~15)+48,z=pos.getZ()&~15;
   if(y+16>=mc.world.getTopYInclusive())throw new IllegalStateException("Test region too high");
   if(!mc.world.getChunkManager().isChunkLoaded(x>>4,z>>4)||!mc.world.getChunkManager().isChunkLoaded((x+16)>>4,z>>4))return;
   a=new GpuChunkCache.Key(x,y,z);b=new GpuChunkCache.Key(x+16,y,z);
   left=new BlockPos(x+15,y+8,z+8);right=left.east();
   var server=mc.getServer();var dimension=mc.world.getRegistryKey();var playerId=mc.player.getUuid();
   server.execute(()->{
    var world=server.getWorld(dimension);
    for(int dz=0;dz<16;dz++)for(int dy=0;dy<16;dy++)for(int dx=0;dx<32;dx++)world.setBlockState(new BlockPos(x+dx,y+dy,z+dz),Blocks.AIR.getDefaultState(),3);
    world.setBlockState(left,Blocks.STONE.getDefaultState(),3);
    var player=server.getPlayerManager().getPlayer(playerId);
    player.changeGameMode(net.minecraft.world.GameMode.SPECTATOR);player.requestTeleport(x+8.5,y+8,z+8.5);
   });
   phase=1;LoggerFactory.getLogger("ZexoraEngine").info("Zexora Alpha3: fixture scheduled A={} B={}",a,b);return;
  }
  int va=WorldMeshPreview.testVertexCount(a),vb=WorldMeshPreview.testVertexCount(b);
  if(ticks%100==0)LoggerFactory.getLogger("ZexoraEngine").info("Zexora Alpha3: phase={} A={} B={} player={} left={} right={}",phase,va,vb,mc.player.getBlockPos(),mc.world.getBlockState(left),mc.world.getBlockState(right));
  if(phase==1&&va==36&&vb==0&&mc.world.getBlockState(left).isOf(Blocks.STONE)){
   edit(mc,true);phase=2;
  }else if(phase==2&&va==30&&vb==30&&mc.world.getBlockState(right).isOf(Blocks.STONE)){
   edit(mc,false);phase=3;
  }else if(phase==3&&va==36&&vb==0&&mc.world.getBlockState(right).isAir()){
   phase=4;LoggerFactory.getLogger("ZexoraEngine").info("Zexora Alpha3: world GPU mutation checks OK");
  }
 }
 private static void edit(MinecraftClient mc,boolean place){
  var server=mc.getServer();var dimension=mc.world.getRegistryKey();
  server.execute(()->server.getWorld(dimension).setBlockState(right,(place?Blocks.STONE:Blocks.AIR).getDefaultState(),3));
 }
}
