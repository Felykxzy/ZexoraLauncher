package dev.zexora.engine;
import java.nio.*;
import org.slf4j.LoggerFactory;
public final class Alpha3Test {
 private Alpha3Test(){}
 private static int indices(short[] blocks,short[] halo){
  byte[] mesh=NativeBridge.buildMeshWithNeighbors(blocks,halo);
  if(mesh==null||mesh.length<8)throw new IllegalStateException("Missing native mesh");
  var b=ByteBuffer.wrap(mesh).order(ByteOrder.LITTLE_ENDIAN);
  int v=b.getInt(),i=b.getInt();
  if(v<0||i<0||8L+28L*v+4L*i!=mesh.length)throw new IllegalStateException("Invalid native mesh");
  return i;
 }
 private static void expect(int actual,int expected){if(actual!=expected)throw new IllegalStateException("Expected "+expected+" indices, got "+actual);}
 public static void run(){
  if(!"1".equals(System.getenv("ZEXORA_ALPHA3"))||!"1".equals(System.getenv("ZEXORA_AUTOTEST")))return;
  ReplacementPolicyTest.run();
  SectionInvalidation.test();
  VertexLighting.test();
  FaceWinding.test();
  CubeFaceValidation.test();
  short[] a=new short[4096],b=new short[4096],ha=new short[1536],hb=new short[1536];
  for(int d=0;d<3;d++){
   java.util.Arrays.fill(a,(short)0);java.util.Arrays.fill(b,(short)0);
   java.util.Arrays.fill(ha,(short)0);java.util.Arrays.fill(hb,(short)0);
   int edge=15*(d==0?1:d==1?16:256);
   a[edge]=1;expect(indices(a,ha),36);
   b[0]=1;ha[(2*d+1)*256]=1;hb[2*d*256]=1;
   expect(indices(a,ha),30);expect(indices(b,hb),30);
   b[0]=0;ha[(2*d+1)*256]=0;
   expect(indices(a,ha),36);expect(indices(b,hb),0);
  }
  LoggerFactory.getLogger("ZexoraEngine").info("Zexora Alpha3: JNI boundary mutation checks OK");
 }
}
