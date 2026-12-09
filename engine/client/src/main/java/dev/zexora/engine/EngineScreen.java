package dev.zexora.engine;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import java.io.IOException;
public final class EngineScreen extends Screen {
 private final Screen parent;
 private EngineSettings settings=EngineSettings.load();
 private String status="";
 public EngineScreen(Screen parent){super(Text.literal("Zexora Graphics"));this.parent=parent;}
 @Override protected void init(){
  int x=width/2-100,y=height/2-65;
  addDrawableChild(ButtonWidget.builder(Text.literal("Preset: "+settings.preset()),b->{
   var values=EngineSettings.Preset.values();settings=new EngineSettings(values[(settings.preset().ordinal()+1)%values.length],settings.experimental(),settings.nativeReplace());b.setMessage(Text.literal("Preset: "+settings.preset()));
  }).dimensions(x,y,200,20).build());
  addDrawableChild(ButtonWidget.builder(Text.literal("Native probe: "+settings.experimental()),b->{
   settings=new EngineSettings(settings.preset(),!settings.experimental(),settings.nativeReplace());b.setMessage(Text.literal("Native probe: "+settings.experimental()));
  }).dimensions(x,y+26,200,20).build());
  addDrawableChild(ButtonWidget.builder(Text.literal("Native terrain: "+(settings.nativeReplace()?"on":"off")),b->{
   settings=new EngineSettings(settings.preset(),settings.experimental(),!settings.nativeReplace());b.setMessage(Text.literal("Native terrain: "+(settings.nativeReplace()?"on":"off")));
  }).dimensions(x,y+52,200,20).build());
  addDrawableChild(ButtonWidget.builder(Text.literal("Save and apply"),b->{
   try{settings.save();client.options.getViewDistance().setValue(settings.preset().distance);client.options.write();close();}
   catch(IOException e){status="Could not save settings";}
  }).dimensions(x,y+78,200,20).build());
  var testButton=ButtonWidget.builder(Text.literal("FPS test ("+Benchmark.MEASURE_SECONDS+" s, in a world)"),b->{
   Benchmark.start(client,"preset="+settings.preset()+" experimental="+settings.experimental()+" nativeTerrain="+settings.nativeReplace());
   client.setScreen(null);
  }).dimensions(x,y+104,200,20).build();
  testButton.active=client.world!=null;
  addDrawableChild(testButton);
  addDrawableChild(ButtonWidget.builder(Text.literal("Cancel"),b->close()).dimensions(x,y+130,200,20).build());
 }
 @Override public void render(DrawContext context,int mouseX,int mouseY,float delta){
  super.render(context,mouseX,mouseY,delta);
  context.drawCenteredTextWithShadow(textRenderer,title,width/2,20,0xffffff);
  context.drawCenteredTextWithShadow(textRenderer,Text.literal("Vanilla renderer active; native probe and terrain need a restart"),width/2,36,0xaaaaaa);
  context.drawCenteredTextWithShadow(textRenderer,Text.literal("Native terrain works only with native probe on"),width/2,48,0xaaaaaa);
  context.drawCenteredTextWithShadow(textRenderer,Text.literal("FPS test: in a world, stand still, run before and after"),width/2,60,0xaaaaaa);
  context.drawCenteredTextWithShadow(textRenderer,Text.literal(status),width/2,height-25,0xff7777);
 }
 @Override public void close(){if(client!=null)client.setScreen(parent);}
}
