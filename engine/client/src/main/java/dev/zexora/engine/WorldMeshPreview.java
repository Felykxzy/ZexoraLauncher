package dev.zexora.engine;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gl.ShaderProgramKeys;
import net.minecraft.client.gl.VertexBuffer;
import net.minecraft.client.gl.GlUsage;
import net.minecraft.client.render.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import org.joml.Matrix4f;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class WorldMeshPreview {
 private record Pending(ClientWorld world, int x,int y,int z,byte[] bytes){}
 private static Pending pending;
 private static ClientWorld owner;
 private static VertexBuffer buffer;
 private static int x,y,z;
 private WorldMeshPreview(){}
 public static void submit(ClientWorld world,int x,int y,int z,byte[] bytes){
  pending=new Pending(world,x,y,z,bytes);
 }
 public static void clear(){
  pending=null;
  if(buffer!=null){buffer.close();buffer=null;}
  owner=null;
 }
 private static void upload(Pending p){
  clear();
  if(p.bytes()==null || p.bytes().length<8)return;
  var data=ByteBuffer.wrap(p.bytes()).order(ByteOrder.LITTLE_ENDIAN);
  int nv=data.getInt(),ni=data.getInt();
  if(nv<=0 || ni<=0 || nv>98304 || ni>147456 || ni%3!=0 || 8L+28L*nv+4L*ni!=p.bytes().length)return;
  int[] indices=new int[ni];
  for(int i=0;i<ni;i++){indices[i]=data.getInt(8+28*nv+4*i);if(indices[i]<0||indices[i]>=nv)return;}
  var builder=Tessellator.getInstance().begin(VertexFormat.DrawMode.TRIANGLES,VertexFormats.POSITION_COLOR);
  for(int i:indices){
   int o=8+28*i;
   int material=data.getInt(o+24);
   float light=0.7f+0.3f*data.getFloat(o+16);
   int r=(int)((material==2?155:160)*light),g=(int)((material==2?100:160)*light),b=(int)((material==2?65:160)*light);
   builder.vertex(data.getFloat(o),data.getFloat(o+4),data.getFloat(o+8)).color(r,g,b,255);
  }
  try(var built=builder.end()){
   buffer=new VertexBuffer(GlUsage.STATIC_WRITE);
   buffer.bind();
   try{buffer.upload(built);}finally{VertexBuffer.unbind();}
  }
  owner=p.world();x=p.x();y=p.y()+24;z=p.z();
 }
 public static void draw(Camera camera,Matrix4f view,Matrix4f projection){
  var world=MinecraftClient.getInstance().world;
  if(pending!=null){var p=pending;pending=null;if(p.world()==world)upload(p);}
  if(owner!=world){clear();return;}
  if(buffer==null)return;
  var pos=camera.getPos();
  var model=new Matrix4f(view).translate((float)(x-pos.x),(float)(y-pos.y),(float)(z-pos.z));
  RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
  buffer.bind();
  try{buffer.draw(model,projection,RenderSystem.getShader());}finally{VertexBuffer.unbind();}
 }
}
