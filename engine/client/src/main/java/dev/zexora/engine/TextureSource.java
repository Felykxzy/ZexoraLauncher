package dev.zexora.engine;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.Identifier;
import javax.imageio.ImageIO;
import java.io.IOException;
public final class TextureSource {
 private TextureSource() {}
 public static byte[] readTile(Identifier texture,int size) throws IOException {
  if(size<1 || size>1024) throw new IOException("Invalid tile size");
  var resource=MinecraftClient.getInstance().getResourceManager().getResource(texture).orElseThrow(()->new IOException("Missing texture: "+texture));
  try(var stream=resource.getInputStream()) {
   var image=ImageIO.read(stream);
   if(image==null || image.getWidth()!=size || image.getHeight()<size) throw new IOException("Unsupported texture dimensions");
   byte[] rgba=new byte[size*size*4];
   for(int y=0;y<size;y++) for(int x=0;x<size;x++){
    int c=image.getRGB(x,y), i=(y*size+x)*4;
    rgba[i]=(byte)(c>>16);rgba[i+1]=(byte)(c>>8);rgba[i+2]=(byte)c;rgba[i+3]=(byte)(c>>24);
   }
   return rgba;
  }
 }
}
