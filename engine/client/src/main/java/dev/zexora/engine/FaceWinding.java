package dev.zexora.engine;
/** Derive triangle orientation from actual quad edges, not the sign of an axis. */
public final class FaceWinding {
 private FaceWinding(){}
 public static int[] order(float[] u,float[] v,float nx,float ny,float nz){
  float dot=(u[1]*v[2]-u[2]*v[1])*nx+(u[2]*v[0]-u[0]*v[2])*ny+(u[0]*v[1]-u[1]*v[0])*nz;
  if(!Float.isFinite(dot)||dot==0)throw new IllegalArgumentException("Degenerate native face");
  return dot>0?new int[]{0,1,2,0,2,3}:new int[]{0,2,1,0,3,2};
 }
 public static void test(){
  for(int d=0;d<3;d++)for(int sign:new int[]{-1,1}){
   float[] u=new float[3],v=new float[3],n=new float[3];u[(d+1)%3]=2;v[(d+2)%3]=3;n[d]=sign;
   if(order(u,v,n[0],n[1],n[2])[1]!=(sign>0?1:2)||order(v,u,n[0],n[1],n[2])[1]!=(sign>0?2:1))throw new IllegalStateException("Face winding mismatch");
  }
  org.slf4j.LoggerFactory.getLogger("ZexoraEngine").info("Zexora Alpha3: face winding checks OK");
 }
}
