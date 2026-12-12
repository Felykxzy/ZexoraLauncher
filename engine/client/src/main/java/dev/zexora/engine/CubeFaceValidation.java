package dev.zexora.engine;
/** Conservative full-face geometry and atlas bounds check; not UV orientation parity. */
public final class CubeFaceValidation {
 private CubeFaceValidation(){}
 private static int endpoint(float v,float lo,float hi){
  if(!Float.isFinite(v)||!(hi>lo))return -1;
  if(Math.abs(v-lo)<1e-5f)return 0;
  if(Math.abs(v-hi)<1e-5f)return 1;
  return -1;
 }
 // Vanilla baking shrinks UVs toward the sprite center to prevent atlas bleeding.
 private static int atlasEndpoint(float value,float lo,float hi){
  if(!Float.isFinite(value)||!(hi>lo))return -1;
  float normalized=(value-lo)/(hi-lo);
  if(normalized>=-0.0001f&&normalized<=0.125f)return 0;
  if(normalized>=0.875f&&normalized<=1.0001f)return 1;
  return -1;
 }
 public static boolean valid(int[] data,int axis,boolean positive,float u0,float u1,float v0,float v1){
  if(data==null||data.length!=32||axis<0||axis>2)return false;
  int mask=0,uvMask=0;
  for(int i=0;i<4;i++){
   int o=i*8,corner=0,bit=0;
   for(int d=0;d<3;d++){
    int p=endpoint(Float.intBitsToFloat(data[o+d]),0,1);
    if(p<0)return false;
    if(d==axis){if(p!=(positive?1:0))return false;}
    else corner|=p<<bit++;
   }
   int u=atlasEndpoint(Float.intBitsToFloat(data[o+4]),u0,u1),v=atlasEndpoint(Float.intBitsToFloat(data[o+5]),v0,v1);
   if(u<0||v<0)return false;
   mask|=1<<corner;uvMask|=1<<(u+2*v);
  }
  return mask==15&&uvMask==15;
 }
 public static void test(){
  int[] a=new int[32];
  for(int i=0;i<4;i++){int o=i*8;a[o]=Float.floatToIntBits(1);a[o+1]=Float.floatToIntBits(i%2);a[o+2]=Float.floatToIntBits(i/2);a[o+4]=Float.floatToIntBits(i%2);a[o+5]=Float.floatToIntBits(i/2);}
  if(!valid(a,0,true,0,1,0,1)||valid(a,0,false,0,1,0,1))throw new IllegalStateException("Cube face validation");
  for(int i=0;i<4;i++){a[i*8+4]=Float.floatToIntBits(i%2==0?.01f:.99f);a[i*8+5]=Float.floatToIntBits(i/2==0?.01f:.99f);}
  if(!valid(a,0,true,0,1,0,1))throw new IllegalStateException("Inset atlas UV rejected");
  a[1]=Float.floatToIntBits(.5f);
  if(valid(a,0,true,0,1,0,1))throw new IllegalStateException("Partial face accepted");
  org.slf4j.LoggerFactory.getLogger("ZexoraEngine").info("Zexora Alpha3: cube face validation checks OK");
 }
}
