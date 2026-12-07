package dev.zexora.engine;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
public final class SectionPreview {
 private static final Identifier ID=Identifier.of("zexora_engine","section_preview");
 private static NativeImageBackedTexture texture;
 private SectionPreview(){}
 public static void set(byte[] rgba){
  if(rgba.length!=262144)return;
  clear();
  NativeImage image=new NativeImage(256,256,false);
  for(int y=0;y<256;y++)for(int x=0;x<256;x++){
   int i=(y*256+x)*4;
   int argb=((rgba[i+3]&255)<<24)|((rgba[i]&255)<<16)|((rgba[i+1]&255)<<8)|(rgba[i+2]&255);
   image.setColorArgb(x,y,argb);
  }
  texture=new NativeImageBackedTexture(image);
  MinecraftClient.getInstance().getTextureManager().registerTexture(ID,texture);
  texture.upload();
 }
 public static void clear(){
  if(texture!=null){
   MinecraftClient.getInstance().getTextureManager().destroyTexture(ID);
   texture=null;
  }
 }
 public static void draw(DrawContext context){
  if(texture==null)return;
  context.fill(6,6,138,138,0xff202020);
  context.drawTexture(RenderLayer::getGuiTextured,ID,8,8,0f,0f,128,128,256,256,256,256);
 }
}
