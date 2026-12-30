package cs;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class Hub extends Screen {
  private final Screen back; private int selected=-1,off;
  private volatile java.util.List<String[]> servers=java.util.List.of(); private volatile boolean dirty; private boolean started; private volatile String note="Loading...";
  public Hub(Screen back){super(Component.literal("CraftShare"));this.back=back;}
  private void load(){
    if(Net.SERVICE.equals(Net.NONE)){note="No group yet. Press Settings";return;}
    note="Loading...";
    new Thread(()->{try{
      Host.token=Net.login();
      var out=new java.util.ArrayList<String[]>();
      for(var e:Host.json(Host.API+"/releases?per_page=100").getAsJsonArray()){
        var o=e.getAsJsonObject();String tag=o.get("tag_name").getAsString();
        if(tag.matches("state(-\\d+)?"))out.add(new String[]{tag,o.get("name").isJsonNull()?tag:o.get("name").getAsString(),"Checking..."});
      }
      Host.cleanupServers(out.stream().map(x->x[0]).collect(java.util.stream.Collectors.toSet()));
      servers=out;note=out.isEmpty()?"No servers yet. Press Create Server":"";dirty=true;
      for(var sv:out){sv[2]=state(sv[0]);}
    }catch(Exception e){note="Error: "+e.getMessage();}dirty=true;},"craftshare-list").start();
  }
  private static String state(String tag){
    try{
      var r=Host.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(Host.API+"/contents/lock"+(tag.equals("state")?"":"-"+tag)+".json"))
        .header("Authorization","Bearer "+Host.token).header("X-Server",tag).timeout(java.time.Duration.ofSeconds(20)).build(),java.net.http.HttpResponse.BodyHandlers.ofString());
      if(r.statusCode()==404)return "Offline. Join to start it";
      var o=com.google.gson.JsonParser.parseString(r.body()).getAsJsonObject();
      var l=com.google.gson.JsonParser.parseString(new String(java.util.Base64.getMimeDecoder().decode(o.get("content").getAsString()))).getAsJsonObject();
      return System.currentTimeMillis()/1000-l.get("time").getAsLong()<180?"Online":"Offline. Join to start it";
    }catch(Exception e){return "Status unknown";}
  }
  private void go(Screen s){minecraft.setScreen(s);}
  static Button tip(Button b,String t){b.setTooltip(Tooltip.create(Component.literal(t)));return b;}
  private int fit(){return Math.max(1,(height-96)/36);}
  private boolean pick(){
    if(selected<0||selected>=servers.size())return false;
    if(Host.select(servers.get(selected)[0]))return true;
    note="Stop your current server first";return false;
  }
  private void join(){if(pick())Host.join(this,Host.DOMAIN,null);}
  @Override protected void init(){
    if(!started){started=true;load();}
    off=Math.max(0,Math.min(off,servers.size()-fit()));
    for(int i=off;i<Math.min(servers.size(),off+fit());i++){int n=i;
      addRenderableWidget(Button.builder(Component.literal(servers.get(i)[1]),b->{if(selected==n)join();else{selected=n;rebuildWidgets();}}).bounds(width/2-152,32+(i-off)*36,304,36).build());}
    int x=width/2-154,y=height-52;
    Button j=addRenderableWidget(Ui.button("Join Server",x,y,100,this::join));
    Button d=addRenderableWidget(Ui.button("Dashboard",x+104,y,100,()->{if(pick())go(new Dash(this));}));
    j.active=d.active=selected>=0&&selected<servers.size();
    addRenderableWidget(Ui.button("Create Server",x+208,y,100,()->go(new Ui.Create(this))));
    addRenderableWidget(Ui.button("Settings",x,y+24,100,()->go(new Options(this))));
    addRenderableWidget(Ui.button("Refresh",x+104,y+24,100,()->{selected=-1;load();rebuildWidgets();}));
    addRenderableWidget(Ui.button("Back",x+208,y+24,100,this::onClose));
  }
  @Override public void render(GuiGraphics g,int mx,int my,float a){
    super.render(g,mx,my,a);
    g.drawString(font,"CraftShare Servers",width/2-font.width("CraftShare Servers")/2,12,0xFFFFFFFF,true);
    var list=servers;
    for(int i=off;i<Math.min(list.size(),off+fit());i++){
      var sv=list.get(i);int x=width/2-152,y=32+(i-off)*36;
      if(i==selected)g.fill(x-1,y-1,x+305,y+37,0xFFFFFFFF);
      g.fill(x,y,x+304,y+36,0xFF000000);
      g.fill(x+2,y+2,x+34,y+34,0xFF4E7A35);
      g.drawString(font,sv[1].isEmpty()?"?":sv[1].substring(0,1).toUpperCase(),x+15,y+14,0xFFFFFFFF,true);
      g.drawString(font,font.plainSubstrByWidth(sv[1],260),x+38,y+4,0xFFFFFFFF,false);
      g.drawString(font,sv[2],x+38,y+17,sv[2].equals("Online")?0xFF55FF55:0xFF808080,false);
    }
    g.drawString(font,note,width/2-font.width(note)/2,height-64,0xFFAAAAAA,false);
  }
  @Override public boolean mouseScrolled(double mx,double my,double sx,double sy){off=Math.max(0,off-(int)Math.signum(sy));rebuildWidgets();return true;}
  @Override public void tick(){if(dirty){dirty=false;rebuildWidgets();}}
  @Override public void onClose(){go(back);}

  static class Options extends Screen {
    private final Screen back; private boolean guide; private StringWidget status;
    Options(Screen back){super(Component.literal("Settings"));this.back=back;}
    @Override protected void init(){
      int x=width/2-150;
      addRenderableWidget(Ui.button(guide?"Show settings":"Show install guide",x,8,300,()->{guide=!guide;rebuildWidgets();}));
      status=null;
      if(guide){
        String[] lines={"JOIN: get the group link from its owner,","paste it in Settings and press Join group.","The owner then adds your username.","CREATE: you need free GitHub and Cloudflare","accounts. Press Copy setup guide in Settings.","Only join people you trust: their server","files and mods run on your PC."};
        for(int i=0;i<lines.length;i++)addRenderableWidget(new StringWidget(x,34+i*12,300,10,Component.literal(lines[i]),font));
      }else{
        addRenderableWidget(Hub.tip(Ui.button("Sign in / copy my ID",x,34,300,Net::test),"Checks your Minecraft account with the CraftShare service"));
        var name=addRenderableWidget(new EditBox(font,x,84,160,20,Component.literal("username")));
        addRenderableWidget(Hub.tip(Ui.button("Add",x+165,84,65,()->Net.allow(name.getValue().trim(),false)),"Let this player use the server you selected in the list"));
        addRenderableWidget(Ui.button("Remove",x+235,84,65,()->Net.allow(name.getValue().trim(),true)));
        status=addRenderableWidget(new StringWidget(x,60,300,10,Component.literal(Net.result),font));
        var link=addRenderableWidget(new EditBox(font,x,112,230,20,Component.literal("group link")));
        link.setMaxLength(200);if(!Net.SERVICE.equals(Net.NONE))link.setValue(Net.SERVICE);
        addRenderableWidget(Ui.button("Join group",x+235,112,65,()->Net.result=Net.join(link.getValue())));
        addRenderableWidget(Ui.button("Create a group: copy setup guide link",x,138,300,()->{minecraft.keyboardHandler.setClipboard("https://github.com/craftshare/craftshare.github.io/blob/main/docs/SETUP.md");Net.result="Copied. Paste it in your browser";}));
        addRenderableWidget(Ui.button("Keep server running after you leave: "+(Host.keep()?"ON":"OFF"),x,164,300,()->{Host.toggleKeep();rebuildWidgets();}));
      }
      addRenderableWidget(Ui.button("Back",x,height-28,300,this::onClose));
    }
    @Override public void tick(){if(status!=null)status.setMessage(Component.literal(Net.result));}
    @Override public void onClose(){minecraft.setScreen(back);}
  }
}
