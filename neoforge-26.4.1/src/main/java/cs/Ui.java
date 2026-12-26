package cs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.*;

public class Ui {
  static void open(Screen s){var mc=Minecraft.getInstance();mc.execute(()->mc.gui.setScreen(s));}
  static Button button(String t,int x,int y,int w,Runnable r){return Button.builder(Component.literal(t),b->r.run()).bounds(x,y,w,20).build();}
  static void center(StringWidget l,String t,net.minecraft.client.gui.Font f,int width){
    var c=Component.literal(t);int w=f.width(c);l.setMessage(c);l.setWidth(w);l.setX((width-w)/2);
  }
  public static class Status extends Screen {
    private final Screen back; private StringWidget line;
    public Status(Screen back){super(Component.literal("CraftShare"));this.back=back;}
    @Override protected void init(){
      line=addRenderableWidget(new StringWidget(0,height/2-20,width,20,Component.empty(),font));
      addRenderableWidget(button("Console",width/2-105,height/2+20,100,()->open(new Dash(this))));
      addRenderableWidget(button("Hide",width/2+5,height/2+20,100,this::onClose));
      tick();
    }
    @Override public void tick(){center(line,Host.last,font,width);}
    @Override public void onClose(){minecraft.gui.setScreen(back);}
  }
  public static class Create extends Screen {
    private final Screen back; private int type, ram=4; private boolean eula; private String name="My server"; private EditBox box;
    private static final String[] TYPES={"fabric","paper","purpur","spigot","bukkit","neoforge","quilt","forge"};
    public Create(Screen back){super(Component.literal("Create server"));this.back=back;}
    @Override protected void init(){
      int x=width/2-100,y=height/2-60;
      if(box!=null)name=box.getValue();
      box=addRenderableWidget(new EditBox(font,x,y-24,200,20,Component.literal("name")));box.setMaxLength(32);box.setValue(name);
      addRenderableWidget(button("Type: "+TYPES[type],x,y,200,()->{type=(type+1)%TYPES.length;rebuildWidgets();}));
      addRenderableWidget(button("RAM: "+ram+" GB",x,y+24,200,()->{ram=ram%12+2;rebuildWidgets();}));
      addRenderableWidget(button("Accept Minecraft EULA: "+(eula?"yes":"no"),x,y+48,200,()->{eula=!eula;rebuildWidgets();}));
      addRenderableWidget(button("Create",x,y+80,200,()->{
        if(!eula)return;
        Host.last="Creating server...";open(new Status(back));
        new Thread(()->{try{Admin.create(TYPES[type],ram,box.getValue());Host.status("Created! Join the server to start it.");}catch(Exception e){Host.status("Error: "+e.getMessage());}}).start();
      }));
      addRenderableWidget(button("Cancel",x,y+104,200,this::onClose));
    }
    @Override public void onClose(){minecraft.gui.setScreen(back);}
  }
}
