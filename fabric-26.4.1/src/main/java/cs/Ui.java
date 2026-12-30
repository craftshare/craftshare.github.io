package cs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.nio.file.Path;
import java.util.*;

public class Ui {
  static void open(Screen s){var mc=Minecraft.getInstance();mc.execute(()->mc.gui.setScreen(s));}
  static Button button(String t,int x,int y,int w,Runnable r){return Button.builder(Component.literal(t),b->r.run()).bounds(x,y,w,20).build();}
  static void center(StringWidget l,String t,net.minecraft.client.gui.Font f,int width){var c=Component.literal(t);int w=f.width(c);l.setMessage(c);l.setWidth(w);l.setX((width-w)/2);}
  public static class Status extends Screen {
    private final Screen back; private StringWidget line;
    public Status(Screen back){super(Component.literal("CraftShare"));this.back=back;}
    @Override protected void init(){line=addRenderableWidget(new StringWidget(0,height/2-20,width,20,Component.empty(),font));addRenderableWidget(button("Console",width/2-105,height/2+20,100,()->open(new Dash(this))));addRenderableWidget(button("Hide",width/2+5,height/2+20,100,this::onClose));tick();}
    @Override public void tick(){center(line,Host.last,font,width);}
    @Override public void extractRenderState(GuiGraphicsExtractor g){super.extractRenderState(g);int x=width/2-150,y=height/2+2;if(Host.progressPct>=0){g.fill(x,y,x+300,y+7,0xFF263746);g.fill(x,y,x+Host.progressPct*3,y+7,0xFF47D7C2);g.fill(x,y,x+Host.progressPct*3,y+2,0xFF9AFFF0);}if(Host.transferActive){String speed=Host.transferDirection+" "+Host.speed();int w=font.width(speed)+12;g.fill(width/2-w/2,y+13,width/2+w/2,y+31,0xFF172532);g.text(font,speed,width/2-font.width(speed)/2,y+17,0xFF91E2D3,false);}}
    @Override public void onClose(){minecraft.gui.setScreen(back);}
  }
  public static class Create extends Screen {
    private final Screen back; private int type,ram=4; private boolean eula,importing=true,bedrock; private String name="My server",source="FIX ME/server-1798327444229"; private EditBox box,path;
    private static final String[] TYPES={"fabric","paper","purpur","spigot","bukkit","neoforge","quilt","forge"};
    public Create(Screen back){super(Component.literal("Create server"));this.back=back;}
    @Override protected void init(){
      int x=width/2-160,y=Math.max(20,height/2-102);if(box!=null)name=box.getValue();if(path!=null)source=path.getValue();
      addRenderableWidget(button(importing?"✓ Import Existing":"Import Existing",x,y,154,()->{importing=true;rebuildWidgets();}));
      addRenderableWidget(button(importing?"New Server":"✓ New Server",x+166,y,154,()->{importing=false;rebuildWidgets();}));
      box=addRenderableWidget(new EditBox(font,x,y+30,320,20,Component.literal("server name")));box.setMaxLength(32);box.setValue(name);
      if(importing){
        path=addRenderableWidget(new EditBox(font,x,y+56,232,20,Component.literal("server folder")));path.setMaxLength(512);path.setValue(source);
        addRenderableWidget(button("Browse...",x+240,y+56,80,()->open(new Browse(this,path.getValue()))));
      }else addRenderableWidget(button("Server type: "+TYPES[type],x,y+56,320,()->{type=(type+1)%TYPES.length;if(!List.of("paper","purpur","spigot","bukkit").contains(TYPES[type]))bedrock=false;rebuildWidgets();}));
      boolean bedrockSupported=importing||List.of("paper","purpur","spigot","bukkit").contains(TYPES[type]);
      Button bed=addRenderableWidget(button(bedrockSupported?"Bedrock crossplay  "+(bedrock?"ON":"OFF"):"Bedrock crossplay requires Paper/Purpur",x,y+82,320,()->{if(bedrockSupported){bedrock=!bedrock;rebuildWidgets();}}));bed.active=bedrockSupported;
      if(bedrock)addRenderableWidget(new StringWidget(x,y+105,320,12,Component.literal("Create Playit Java + Bedrock tunnels once."),font));
      int cy=y+120;
      addRenderableWidget(button("Memory  "+ram+" GB",x,cy,154,()->{ram=ram%12+2;rebuildWidgets();}));
      addRenderableWidget(button("EULA  "+(eula?"Accepted":"Required"),x+166,cy,154,()->{eula=!eula;rebuildWidgets();}));
      addRenderableWidget(button(importing?"Upload server":"Create server",x,cy+28,320,()->{
        if(!eula)return;
        String serverName=box.getValue().isBlank()?"My server":box.getValue();Path folder=Path.of(importing?path.getValue():"");boolean useImport=importing;int memory=ram;String loader=TYPES[type];
        Host.last=useImport?"Preparing server upload...":"Creating server...";open(new Status(back));
        boolean useBedrock=bedrock;new Thread(()->{try{if(useImport)Admin.importPurpur(folder,memory,serverName,useBedrock);else Admin.create(loader,memory,serverName,useBedrock);Host.status("Created! Join the server to start it.");}catch(Exception e){Host.status("Error: "+e.getMessage());}}).start();
      }));
      addRenderableWidget(button("Cancel",x,cy+54,320,this::onClose));
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g){
      int x=width/2-160,y=Math.max(20,height/2-102);
      g.fill(0,0,width,height,0xFF0B131B);g.fill(x-18,y-28,x+338,y+204,0xFF111D28);g.fill(x-18,y-28,x+338,y-26,0xFF47D7C2);
      g.fill(x-18,y+8,x+338,y+9,0xFF263746);
      super.extractRenderState(g);
      g.text(font,"SERVER SETUP",x,y-19,0xFFEAF2F8,true);
      g.text(font,"NAME",x,y+22,0xFF91A4B5,false);
    }
    @Override public void onClose(){minecraft.gui.setScreen(back);}
  }
  public static class ServerOptions extends Screen {
    private final Screen back;private final String id,name;private Boolean bedrock;private boolean loading=true,saving;private String note="Loading saved server settings...";private Button toggle;
    public ServerOptions(Screen back,String id,String name){super(Component.literal("Server options"));this.back=back;this.id=id;this.name=name;}
    @Override protected void init(){
      int x=width/2-160,y=height/2-70;
      addRenderableWidget(new StringWidget(x,y-32,320,20,Component.literal(name),font));
      toggle=addRenderableWidget(button("Loading Bedrock setting...",x,y,320,()->change()));toggle.active=false;
      addRenderableWidget(button("Back",x,y+76,320,this::onClose));
      if(loading)new Thread(()->{try{boolean current=Admin.bedrockEnabled(id);minecraft.execute(()->{bedrock=current;loading=false;note=current?"Bedrock is enabled; Geyser and Floodgate install at next host start.":"Bedrock is disabled.";refresh();});}catch(Exception e){minecraft.execute(()->{loading=false;note="Could not load setting: "+e.getMessage();refresh();});}} ,"craftshare-server-options").start();
    }
    private void change(){if(loading||saving||bedrock==null)return;boolean next=!bedrock;saving=true;refresh();new Thread(()->{try{Admin.setBedrock(id,next);minecraft.execute(()->{bedrock=next;saving=false;note=next?"Saved. Geyser and Floodgate install when the server next starts.":"Saved. Managed Geyser and Floodgate will be disabled at next start.";refresh();});}catch(Exception e){minecraft.execute(()->{saving=false;note="Could not save: "+e.getMessage();refresh();});}},"craftshare-bedrock-setting").start();}
    private void refresh(){if(toggle!=null){toggle.setMessage(Component.literal(loading?"Loading Bedrock setting...":"Bedrock compatibility  ["+(Boolean.TRUE.equals(bedrock)?"x":" ")+"]"));toggle.active=!loading&&!saving&&bedrock!=null;}}
    @Override public void extractRenderState(GuiGraphicsExtractor g){int x=width/2-178,y=height/2-104;g.fill(0,0,width,height,0xFF0B131B);g.fill(x,y,x+356,y+192,0xFF111D28);g.fill(x,y,x+356,y+2,0xFF47D7C2);super.extractRenderState(g);g.text(font,"SERVER OPTIONS",width/2-font.width("SERVER OPTIONS")/2,y+16,0xFFEAF2F8,true);String shown=font.plainSubstrByWidth(note,320);g.text(font,shown,width/2-font.width(shown)/2,y+118,0xFF91A4B5,false);if(Boolean.TRUE.equals(bedrock)){String hint="Playit Java and Bedrock tunnels need one-time setup.";g.text(font,hint,width/2-font.width(hint)/2,y+140,0xFF91A4B5,false);}}
    @Override public void onClose(){minecraft.gui.setScreen(back);}
  }
  private static class Browse extends Screen {
    private final Create parent;private Path folder;private List<Path> dirs=List.of();private int off;private String error="";
    Browse(Create parent,String initial){super(Component.literal("Choose server folder"));this.parent=parent;Path p;try{p=Path.of(initial).toAbsolutePath().normalize();if(!java.nio.file.Files.isDirectory(p))p=Path.of("").toAbsolutePath().normalize();}catch(Exception e){p=Path.of("").toAbsolutePath().normalize();}folder=p;refresh();}
    private void refresh(){try(var stream=java.nio.file.Files.list(folder)){dirs=stream.filter(java.nio.file.Files::isDirectory).sorted(Comparator.comparing(p->p.getFileName().toString(),String.CASE_INSENSITIVE_ORDER)).toList();error="";}catch(Exception e){dirs=List.of();error="Can't read folder: "+e.getMessage();}}
    private void move(Path p){folder=p.normalize();off=0;refresh();rebuildWidgets();}
    @Override protected void init(){
      int x=width/2-170,y=44,fit=Math.max(1,(height-170)/24);off=Math.max(0,Math.min(off,Math.max(0,dirs.size()-fit)));
      addRenderableWidget(button("Up",x,y,54,()->{if(folder.getParent()!=null)move(folder.getParent());}));
      addRenderableWidget(button("Use this folder",x+60,y,174,()->{parent.source=folder.toString();minecraft.gui.setScreen(parent);}));
      addRenderableWidget(button("Cancel",x+240,y,100,this::onClose));
      for(int i=off;i<Math.min(dirs.size(),off+fit);i++){Path p=dirs.get(i);addRenderableWidget(button(p.getFileName()+"/",x,y+56+(i-off)*24,340,()->move(p)));}
    }
    @Override public boolean mouseScrolled(double mx,double my,double sx,double sy){int fit=Math.max(1,(height-170)/24);off=Math.max(0,Math.min(off-(int)Math.signum(sy),Math.max(0,dirs.size()-fit)));rebuildWidgets();return true;}
    @Override public void extractRenderState(GuiGraphicsExtractor g){g.fill(0,0,width,height,0xFF0C141D);super.extractRenderState(g);g.text(font,"CHOOSE A SERVER FOLDER",width/2-font.width("CHOOSE A SERVER FOLDER")/2,18,0xFFEAF2F8,true);String p=font.plainSubstrByWidth(folder.toString(),width-40);g.text(font,p,width/2-font.width(p)/2,76,0xFF91A4B5,false);if(!error.isEmpty()){String e=font.plainSubstrByWidth(error,width-40);g.text(font,e,width/2-font.width(e)/2,height-38,0xFFFF8A8A,false);}}
    @Override public void onClose(){minecraft.gui.setScreen(parent);}
  }
}
