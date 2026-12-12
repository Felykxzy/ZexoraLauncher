package dev.zexora.engine;

import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.LightType;

/** Experimental vertex shading for full-cube preview meshes. Not vanilla parity proof. */
public final class VertexLighting {
 private VertexLighting(){}
 static float ao(boolean a,boolean b,boolean diagonal){
  return 1f-.2f*((a?1:0)+(b?1:0)+((a&&b)||diagonal?1:0));
 }
 static float brightness(int sky,int block,int darkness){
  return .2f+.8f*Math.max(Math.max(0,sky-darkness),block)/15f;
 }
 public static int sample(ClientWorld world,double x,double y,double z,
                          float nx,float ny,float nz,float[] du,float[] dv,int w,int h,int cu,int cv){
  double ux=du[0]/w,uy=du[1]/w,uz=du[2]/w;
  double vx=dv[0]/h,vy=dv[1]/h,vz=dv[2]/h;
  double su=cu==0?1:-1,sv=cv==0?1:-1;
  BlockPos center=BlockPos.ofFloored(x+nx*.5+su*ux*.5+sv*vx*.5,
   y+ny*.5+su*uy*.5+sv*vy*.5,z+nz*.5+su*uz*.5+sv*vz*.5);
  BlockPos a=center.add((int)Math.round(-su*ux),(int)Math.round(-su*uy),(int)Math.round(-su*uz));
  BlockPos b=center.add((int)Math.round(-sv*vx),(int)Math.round(-sv*vy),(int)Math.round(-sv*vz));
  BlockPos d=a.add(b.getX()-center.getX(),b.getY()-center.getY(),b.getZ()-center.getZ());
  boolean oa=world.getBlockState(a).isOpaqueFullCube(),ob=world.getBlockState(b).isOpaqueFullCube();
  boolean od=world.getBlockState(d).isOpaqueFullCube();
  float sum=0;
  for(BlockPos p:new BlockPos[]{center,a,b,oa&&ob?center:d}){
   sum+=brightness(world.getLightLevel(LightType.SKY,p),world.getLightLevel(LightType.BLOCK,p),world.getAmbientDarkness());
  }
  float shade=ny>0?1f:ny<0?.5f:Math.abs(nx)>.5f?.6f:.8f;
  return Math.max(0,Math.min(255,Math.round(255*sum*.25f*shade*ao(oa,ob,od))));
 }
 public static void test(){
  if(Math.abs(ao(false,false,false)-1)>1e-6||Math.abs(ao(true,true,false)-.4f)>1e-6||
     Math.abs(ao(false,false,true)-.8f)>1e-6||Math.abs(ao(true,false,false)-.8f)>1e-6||
     Math.abs(brightness(15,0,0)-1)>1e-6||Math.abs(brightness(0,15,0)-1)>1e-6||
     Math.abs(brightness(15,0,15)-.2f)>1e-6||Math.abs(brightness(0,0,0)-.2f)>1e-6)
   throw new IllegalStateException("Vertex lighting regression");
  org.slf4j.LoggerFactory.getLogger("ZexoraEngine").info("Zexora Alpha3: vertex lighting checks OK");
 }
}
