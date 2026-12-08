package dev.zexora.engine;
import net.minecraft.block.BlockState;
import net.minecraft.util.Identifier;
import net.minecraft.registry.Registries;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import java.util.*;
public final class BlockPalette {
 private final Map<BlockState,Short> ids=new HashMap<>();
 private final List<Identifier> textures=new ArrayList<>();
 public short encode(BlockState state,ClientWorld world,BlockPos pos){
  if(state.isAir() || !state.isOpaqueFullCube())return 0;
  var known=ids.get(state);
  if(known!=null)return known;
  if(textures.size()>=4096)return 0;
  var id=Registries.BLOCK.getId(state.getBlock());
  var texture=Identifier.of(id.getNamespace(),"textures/block/"+id.getPath()+".png");
  if(net.minecraft.client.MinecraftClient.getInstance().getResourceManager().getResource(texture).isEmpty())return 0;
  short value=(short)(textures.size()+1);
  ids.put(state,value);textures.add(Identifier.of(id.getNamespace(),"block/"+id.getPath()));return value;
 }
 public List<Identifier> textures(){return List.copyOf(textures);}
}
