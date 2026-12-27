package cs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.nio.file.Path;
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
    private final Screen back; private int type, ram=4; private boolean eula, importing=true; private String name="My server",source="FIX ME/server-1798327444229"; private EditBox box,path;
    private static final String[] TYPES={"fabric","paper","purpur","spigot","bukkit","neoforge","quilt","forge"};
    public Create(Screen back){super(Component.literal("Create server"));this.back=back;}
    @Override protected void init(){
      int x=width/2-150,y=Math.max(20,height/2-112);
      if(box!=null)name=box.getValue();
      if(path!=null)source=path.getValue();
      addRenderableWidget(button(importing?"Import existing server":"Create a new server",x,y,300,()->{importing=!importing;rebuildWidgets();}));
      box=addRenderableWidget(new EditBox(font,x,y+26,300,20,Component.literal("name")));box.setMaxLength(32);box.setValue(name);
      if(importing){
        path=addRenderableWidget(new EditBox(font,x,y+50,300,20,Component.literal("server folder")));path.setMaxLength(512);path.setValue(source);
        addRenderableWidget(new StringWidget(x,y+73,300,18,Component.literal("Folder must contain server.jar and world/level.dat"),font));
      }else addRenderableWidget(button("Type: "+TYPES[type],x,y+50,300,()->{type=(type+1)%TYPES.length;rebuildWidgets();}));
      int controlsY=y+(importing?96:74);
      addRenderableWidget(button("RAM: "+ram+" GB",x,controlsY,145,()->{ram=ram%12+2;rebuildWidgets();}));
      addRenderableWidget(button("Accept EULA: "+(eula?"yes":"no"),x+155,controlsY,145,()->{eula=!eula;rebuildWidgets();}));
      addRenderableWidget(button(importing?"Upload Purpur server":"Create",x,controlsY+26,300,()->{
        if(!eula)return;
        String serverName=box.getValue().isBlank()?"My server":box.getValue();Path folder=Path.of(importing?path.getValue():"");boolean useImport=importing;int memory=ram;
        Host.last=useImport?"Packing and uploading Purpur server...":"Creating server...";open(new Status(back));
        new Thread(()->{try{if(useImport)Admin.importPurpur(folder,memory,serverName);else Admin.create(TYPES[type],memory,serverName);Host.status("Created! Join the server to start it.");}catch(Exception e){Host.status("Error: "+e.getMessage());}}).start();
      }));
      addRenderableWidget(button("Cancel",x,controlsY+50,300,this::onClose));
    }
    @Override public void onClose(){minecraft.gui.setScreen(back);}
  }
}
