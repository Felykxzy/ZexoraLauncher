package dev.zexora.engine;
import net.minecraft.client.gl.VertexBuffer;
import java.util.*;
public final class GpuChunkCache implements AutoCloseable {
 public record Key(int x,int y,int z){}
 private record Entry(VertexBuffer buffer,long bytes){}
 private final LinkedHashMap<Key,Entry> entries=new LinkedHashMap<>(16,0.75f,true);
 private final long budget;
 private long used;
 public GpuChunkCache(long budget){if(budget<=0)throw new IllegalArgumentException();this.budget=budget;}
 public boolean contains(Key key){return entries.containsKey(key);}
 public VertexBuffer get(Key key){var e=entries.get(key);return e==null?null:e.buffer();}
 public boolean put(Key key,VertexBuffer buffer,long bytes){
  if(bytes<=0||bytes>budget){buffer.close();return false;}
  remove(key);
  while(used>budget-bytes)remove(entries.keySet().iterator().next());
  entries.put(key,new Entry(buffer,bytes));used+=bytes;return true;
 }
 public void remove(Key key){var e=entries.remove(key);if(e!=null){used-=e.bytes();e.buffer().close();}}
 public long used(){return used;}
 public void close(){while(!entries.isEmpty())remove(entries.keySet().iterator().next());}
}
