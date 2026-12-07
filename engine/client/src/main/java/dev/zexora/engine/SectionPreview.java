package dev.zexora.engine;
import net.minecraft.client.gui.DrawContext;
public final class SectionPreview {
 private static byte[] pixels;
 private SectionPreview(){}
 public static void set(byte[] rgba){pixels=rgba.length==262144?rgba.clone():null;}
 public static void clear(){pixels=null;}
 public static void draw(DrawContext context){
  if(pixels==null)return;
  int x0=8,y0=8;
  context.fill(x0-2,y0-2,x0+130,y0+130,0xff202020);
  for(int y=0;y<128;y++)for(int x=0;x<128;x++){
   int i=(2*x+512*y)*4;
   int color=0xff000000|((pixels[i]&255)<<16)|((pixels[i+1]&255)<<8)|(pixels[i+2]&255);
   context.fill(x0+x,y0+y,x0+x+1,y0+y+1,color);
  }
 }
}
