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
      addRenderableWidget(button("Console",width/2-105,height/2+20,100,()->open(new Console(this))));
      addRenderableWidget(button("Hide",width/2+5,height/2+20,100,this::onClose));
      tick();
    }
    @Override public void tick(){center(line,Host.last,font,width);}
    @Override public void onClose(){minecraft.gui.setScreen(back);}
  }
  public static class Create extends Screen {
    private final Screen back; private int type, ram=4; private boolean eula;
    private static final String[] TYPES={"fabric","paper","purpur","spigot","bukkit","neoforge","quilt","forge"};
    public Create(Screen back){super(Component.literal("Create server"));this.back=back;}
    @Override protected void init(){
      int x=width/2-100,y=height/2-60;
      addRenderableWidget(button("Type: "+TYPES[type],x,y,200,()->{type=(type+1)%TYPES.length;rebuildWidgets();}));
      addRenderableWidget(button("RAM: "+ram+" GB",x,y+24,200,()->{ram=ram%12+2;rebuildWidgets();}));
      addRenderableWidget(button("Accept Minecraft EULA: "+(eula?"yes":"no"),x,y+48,200,()->{eula=!eula;rebuildWidgets();}));
      addRenderableWidget(button("Create",x,y+80,200,()->{
        if(!eula)return;
        Host.last="Creating server...";open(new Status(back));
        new Thread(()->{try{Admin.create(TYPES[type],ram);Host.status("Created! Join the server to start it.");}catch(Exception e){Host.status("Error: "+e.getMessage());}}).start();
      }));
      addRenderableWidget(button("Cancel",x,y+104,200,this::onClose));
    }
    @Override public void onClose(){minecraft.gui.setScreen(back);}
  }
  public static class Console extends Screen {
    private final Screen back; private final List<StringWidget> rows=new ArrayList<>(); private EditBox input; private StringWidget players;
    public Console(Screen back){super(Component.literal("Server console"));this.back=back;}
    @Override protected void init(){
      rows.clear();
      players=addRenderableWidget(new StringWidget(10,6,width-20,10,Component.empty(),font));
      for(int y=20;y<height-64;y+=10)rows.add(addRenderableWidget(new StringWidget(10,y,width-20,10,Component.empty(),font)));
      int y=height-52;
      addRenderableWidget(button("Start",10,y,60,()->{if(minecraft.getConnection()==null)Host.join(back,Host.DOMAIN,null);}));
      addRenderableWidget(button("Stop",75,y,60,()->Admin.power("stop")));
      addRenderableWidget(button("Restart",140,y,60,()->Admin.power("restart")));
      addRenderableWidget(button("Back",width-65,y,55,this::onClose));
      if(!Admin.op())return;
      input=addRenderableWidget(new EditBox(font,10,height-28,width-200,20,Component.literal("command")));
      input.setMaxLength(256);
      addRenderableWidget(button("Send",width-185,height-28,55,()->{
        String c=input.getValue().replaceFirst("^/","");input.setValue("");
        if(c.isBlank()||!Admin.op())return;
        if(Host.hosting)Host.command(c);else if(minecraft.getConnection()!=null)minecraft.getConnection().sendCommand(c);
      }));
      addRenderableWidget(button("Delete data",width-125,height-28,115,()->Admin.wipe(input.getValue().trim())));
    }
    @Override public void onFilesDrop(List<java.nio.file.Path> files){files.forEach(Admin::addJar);}
    @Override public void tick(){
      var c=minecraft.getConnection();
      players.setMessage(Component.literal("Players: "+(c==null?"not connected":String.join(", ",c.getOnlinePlayers().stream().map(p->p.getProfile().name()).toList()))));
      var lines=Host.lines();
      for(int i=0;i<rows.size();i++){
        int j=lines.size()-rows.size()+i;
        rows.get(i).setMessage(Component.literal(j<0?"":font.plainSubstrByWidth(lines.get(j),width-20)));
      }
    }
    @Override public void onClose(){minecraft.gui.setScreen(back);}
  }
}
