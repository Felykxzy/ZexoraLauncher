package dev.zexora.engine;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gl.ShaderProgramKeys;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.gl.GlUsage;
import net.minecraft.client.render.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.LightType;
import org.joml.Matrix4f;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class WorldMeshPreview {
 private record Pending(ClientWorld world,int x,int y,int z,byte[] bytes){}
 private static final Identifier[] TEXTURES={
  Identifier.of("minecraft","textures/block/stone.png"),
  Identifier.of("minecraft","textures/block/dirt.png"),
  Identifier.of("minecraft","textures/block/cobblestone.png"),
  Identifier.of("minecraft","textures/block/granite.png"),
  Identifier.of("minecraft","textures/block/diorite.png"),
  Identifier.of("minecraft","textures/block/andesite.png"),
  Identifier.of("minecraft","textures/block/deepslate.png"),
  Identifier.of("minecraft","textures/block/cobbled_deepslate.png"),
  Identifier.of("minecraft","textures/block/sand.png"),
  Identifier.of("minecraft","textures/block/red_sand.png"),
  Identifier.of("minecraft","textures/block/gravel.png"),
  Identifier.of("minecraft","textures/block/oak_planks.png"),
  Identifier.of("minecraft","textures/block/spruce_planks.png"),
  Identifier.of("minecraft","textures/block/birch_planks.png"),
  Identifier.of("minecraft","textures/block/bricks.png"),
  Identifier.of("minecraft","textures/block/stone_bricks.png"),
  Identifier.of("minecraft","textures/block/netherrack.png"),
  Identifier.of("minecraft","textures/block/end_stone.png")
 };
 private static final VertexBuffer[] buffers=new VertexBuffer[TEXTURES.length];
 private static Pending pending;
 private static ClientWorld owner;
 private static int x,y,z;
 private WorldMeshPreview(){}
 public static void submit(ClientWorld world,int x,int y,int z,byte[] bytes){
  pending=new Pending(world,x,y,z,bytes);
 }
 public static void clear(){
  pending=null;
  for(int i=0;i<buffers.length;i++){if(buffers[i]!=null){buffers[i].close();buffers[i]=null;}}
  owner=null;
 }
 private static void upload(Pending p){
  clear();
  if(p.bytes()==null || p.bytes().length<8)return;
  var data=ByteBuffer.wrap(p.bytes()).order(ByteOrder.LITTLE_ENDIAN);
  int nv=data.getInt(),ni=data.getInt();
  if(nv<=0 || ni<=0 || nv>98304 || ni>147456 || nv%4!=0 || ni%6!=0 || 8L+28L*nv+4L*ni!=p.bytes().length)return;
  int[] indices=new int[ni];
  for(int i=0;i<ni;i++){indices[i]=data.getInt(8+28*nv+4*i);if(indices[i]<0||indices[i]>=nv)return;}
  for(int material=1;material<=TEXTURES.length;material++){
   boolean found=false;
   for(int i:indices)if(data.getInt(8+28*i+24)==material){found=true;break;}
   if(!found)continue;
   var builder=Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES,VertexFormats.POSITION_TEXTURE_COLOR);
   for(int i:indices){
    int o=8+28*i;
    if(data.getInt(o+24)!=material)continue;
    float px=data.getFloat(o),py=data.getFloat(o+4),pz=data.getFloat(o+8);
    float nx=data.getFloat(o+12),ny=data.getFloat(o+16),nz=data.getFloat(o+20);
    // Project local voxel coordinates onto the face plane; standalone textures repeat.
    float u=Math.abs(nx)>0.5f?pz:px;
    float v=Math.abs(ny)>0.5f?pz:-py;
    var sample=BlockPos.ofFloored(p.x()+px+nx*0.5,p.y()+py+ny*0.5,p.z()+pz+nz*0.5);
    int sky=p.world().getLightLevel(LightType.SKY,sample);
    int block=p.world().getLightLevel(LightType.BLOCK,sample);
    float ambient=0.2f+0.8f*Math.max(sky,block)/15f;
    float shade=ny>0?1f:ny<0?0.5f:Math.abs(nx)>0.5f?0.6f:0.8f;
    int light=Math.max(0,Math.min(255,Math.round(255*ambient*shade)));
    builder.vertex(px,py,pz).texture(u,v).color(light,light,light,255);
   }
   var built=builder.end();
   var buffer=new VertexBuffer(GlUsage.STATIC_WRITE);
   buffers[material-1]=buffer;
   buffer.bind();
   try{buffer.upload(built);}finally{VertexBuffer.unbind();}
  }
  owner=p.world();x=p.x();y=p.y()+24;z=p.z();
 }
 public static void draw(Camera camera,Matrix4f view,Matrix4f projection){
  var world=MinecraftClient.getInstance().world;
  if(pending!=null){var p=pending;pending=null;if(p.world()==world)upload(p);}
  if(owner!=world){clear();return;}
  if(owner==null)return;
  var pos=camera.getPos();
  var model=new Matrix4f(view).translate((float)(x-pos.x),(float)(y-pos.y),(float)(z-pos.z));
  var oldShader=RenderSystem.getShader();
  int oldTexture=RenderSystem.getShaderTexture(0);
  try{
   RenderSystem.setShader(ShaderProgramKeys.POSITION_TEX_COLOR);
   for(int i=0;i<buffers.length;i++){
    if(buffers[i]==null)continue;
    RenderSystem.setShaderTexture(0,TEXTURES[i]);
    // Explicit repeat avoids relying on resource texture defaults.
    int texture=RenderSystem.getShaderTexture(0);
    org.lwjgl.opengl.GL11.glBindTexture(org.lwjgl.opengl.GL11.GL_TEXTURE_2D,texture);
    int wrapS=org.lwjgl.opengl.GL11.glGetTexParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D,org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_S);
    int wrapT=org.lwjgl.opengl.GL11.glGetTexParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D,org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_T);
    org.lwjgl.opengl.GL11.glTexParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D,org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_S,org.lwjgl.opengl.GL11.GL_REPEAT);
    org.lwjgl.opengl.GL11.glTexParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D,org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_T,org.lwjgl.opengl.GL11.GL_REPEAT);
    try{
    buffers[i].bind();
    buffers[i].draw(model,projection,RenderSystem.getShader());
    }finally{
     org.lwjgl.opengl.GL11.glTexParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D,org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_S,wrapS);
     org.lwjgl.opengl.GL11.glTexParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D,org.lwjgl.opengl.GL11.GL_TEXTURE_WRAP_T,wrapT);
    }
   }
  }finally{
   VertexBuffer.unbind();
   RenderSystem.setShaderTexture(0,oldTexture);
   RenderSystem.setShader(oldShader);
  }
 }
}
