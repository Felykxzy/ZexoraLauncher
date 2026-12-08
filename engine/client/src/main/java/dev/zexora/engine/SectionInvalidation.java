package dev.zexora.engine;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.client.world.ClientWorld;
public final class SectionInvalidation {
 private SectionInvalidation(){}
 private static ClientWorld owner;
 private static Consumer<GpuChunkCache.Key> listener;
 public static void bind(ClientWorld world,Consumer<GpuChunkCache.Key> callback){owner=world;listener=callback;}
 public static Set<GpuChunkCache.Key> affected(int x,int y,int z){
  int bx=x&~15,by=y&~15,bz=z&~15;
  var keys=new LinkedHashSet<GpuChunkCache.Key>();
  int[] dx=offsets(x),dy=offsets(y),dz=offsets(z);
  for(int i:dx)for(int j:dy)for(int k:dz)
   keys.add(new GpuChunkCache.Key(bx+i,by+j,bz+k));
  return keys;
 }
 private static int[] offsets(int coordinate){
  return switch(coordinate&15){case 0 -> new int[]{0,-16};case 15 -> new int[]{0,16};default -> new int[]{0};};
 }
 public static void changed(ClientWorld world,int x,int y,int z){
  if(world==owner&&listener!=null)for(var key:affected(x,y,z))listener.accept(key);
 }
 public static void test(){
  if(affected(8,8,8).size()!=1||affected(15,8,8).size()!=2||
     affected(15,15,8).size()!=4||affected(15,15,15).size()!=8)
   throw new IllegalStateException("Section invalidation boundaries");
  var expected=new HashSet<GpuChunkCache.Key>();
  for(int x:new int[]{-16,0})for(int y:new int[]{-16,-32})for(int z:new int[]{0,-16})
   expected.add(new GpuChunkCache.Key(x,y,z));
  if(!affected(-1,-16,0).equals(expected))
   throw new IllegalStateException("Negative section corner invalidation");
  org.slf4j.LoggerFactory.getLogger("ZexoraEngine").info("Zexora Alpha3: invalidation boundary checks OK");
 }
}
