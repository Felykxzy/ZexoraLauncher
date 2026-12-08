package dev.zexora.engine;
import net.minecraft.block.BlockState;
import net.minecraft.util.Identifier;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import java.util.*;
public final class BlockPalette {
 private final Map<Identifier,Short> ids=new HashMap<>();
 private final List<Identifier> textures=new ArrayList<>();
 public short encode(BlockState state,ClientWorld world,BlockPos pos){
  if(state.isAir() || !state.isOpaqueFullCube())return 0;
  var model=net.minecraft.client.MinecraftClient.getInstance().getBlockRenderManager().getModel(state);
  Identifier sprite=null;
  var random=net.minecraft.util.math.random.Random.create();
  random.setSeed(state.getRenderingSeed(pos));
  if(!model.getQuads(state,null,random).isEmpty())return 0;
  for(var face:net.minecraft.util.math.Direction.values()){
   random.setSeed(state.getRenderingSeed(pos));
   var quads=model.getQuads(state,face,random);
   if(quads.size()!=1)return 0;
   var quad=quads.get(0);
   if(quad.hasTint()||!CubeFaceValidation.valid(quad.getVertexData(),face.getAxis().ordinal(),face.getDirection()==net.minecraft.util.math.Direction.AxisDirection.POSITIVE,quad.getSprite().getMinU(),quad.getSprite().getMaxU(),quad.getSprite().getMinV(),quad.getSprite().getMaxV()))return 0;
   var candidate=quad.getSprite().getContents().getId();
   if(sprite!=null&&!sprite.equals(candidate))return 0;
   sprite=candidate;
  }
  if(sprite==null)return 0;
  var known=ids.get(sprite);
  if(known!=null)return known;
  if(textures.size()>=4096)return 0;
  short value=(short)(textures.size()+1);
  ids.put(sprite,value);textures.add(sprite);return value;
 }
 public List<Identifier> textures(){return List.copyOf(textures);}
}
