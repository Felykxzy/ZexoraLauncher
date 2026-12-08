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
  keys.add(new GpuChunkCache.Key(bx,by,bz));
  if((x&15)==0)keys.add(new GpuChunkCache.Key(bx-16,by,bz));
  if((x&15)==15)keys.add(new GpuChunkCache.Key(bx+16,by,bz));
  if((y&15)==0)keys.add(new GpuChunkCache.Key(bx,by-16,bz));
  if((y&15)==15)keys.add(new GpuChunkCache.Key(bx,by+16,bz));
  if((z&15)==0)keys.add(new GpuChunkCache.Key(bx,by,bz-16));
  if((z&15)==15)keys.add(new GpuChunkCache.Key(bx,by,bz+16));
  return keys;
 }
 public static void changed(ClientWorld world,int x,int y,int z){
  if(world==owner&&listener!=null)for(var key:affected(x,y,z))listener.accept(key);
 }
 public static void test(){
  if(affected(8,8,8).size()!=1||affected(15,15,15).size()!=4||
     !affected(-1,-16,0).equals(Set.of(new GpuChunkCache.Key(-16,-16,0),new GpuChunkCache.Key(0,-16,0),new GpuChunkCache.Key(-16,-32,0),new GpuChunkCache.Key(-16,-16,-16))))throw new IllegalStateException("Section invalidation boundaries");
  org.slf4j.LoggerFactory.getLogger("ZexoraEngine").info("Zexora Alpha3: invalidation boundary checks OK");
 }
}
