package cs;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class Hub extends Screen {
  private final Screen back; private int selected=-1,off;
  private volatile java.util.List<String[]> servers=java.util.List.of(); private volatile boolean dirty; private boolean started,renaming; private volatile String note="Loading..."; private EditBox renameBox; private String deleteArmed="";
  public Hub(Screen back){super(Component.literal("CraftShare"));this.back=back;}
  private void load(){
    if(Net.SERVICE.equals(Net.NONE)){note="No group yet. Press Settings";return;}
    note="Loading...";
    new Thread(()->{try{
      Host.token=Net.login();
      var out=new java.util.ArrayList<String[]>();
      for(var e:Host.json(Host.API+"/releases?per_page=100").getAsJsonArray()){
        var o=e.getAsJsonObject();String tag=o.get("tag_name").getAsString();
        if(tag.startsWith("state"))out.add(new String[]{tag,o.get("name").isJsonNull()?tag:o.get("name").getAsString(),"Checking..."});
      }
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
  private void go(Screen s){minecraft.gui.setScreen(s);}
  static Button tip(Button b,String t){b.setTooltip(Tooltip.create(Component.literal(t)));return b;}
  private int fit(){return Math.max(1,(height-96)/36);}
  private boolean pick(){
    if(selected<0||selected>=servers.size())return false;
    if(Host.select(servers.get(selected)[0]))return true;
    note="Stop your current server first";return false;
  }
  private void join(){if(pick())Host.join(this,Host.DOMAIN,null);}
  private void rename(){
    if(selected<0||selected>=servers.size())return;
    renaming=true;rebuildWidgets();
  }
  private void saveRename(){
    if(selected<0||selected>=servers.size())return;
    String id=servers.get(selected)[0],name=renameBox.getValue().trim();if(name.isEmpty()||name.length()>32){note="Name must be 1 to 32 characters";return;}
    renaming=false;note="Renaming server...";new Thread(()->{try{Admin.renameServer(id,name);note="Server renamed";load();}catch(Exception e){note="Rename failed: "+e.getMessage();}dirty=true;}).start();rebuildWidgets();
  }
  private void delete(){
    if(selected<0||selected>=servers.size())return;
    String id=servers.get(selected)[0];if(!deleteArmed.equals(id)){deleteArmed=id;note="Click Delete again to remove this server and its saved world";rebuildWidgets();return;}
    deleteArmed="";note="Deleting server...";new Thread(()->{try{Admin.deleteServer(id);selected=-1;note="Server deleted";load();}catch(Exception e){note="Delete failed: "+e.getMessage();}dirty=true;}).start();rebuildWidgets();
  }
  @Override protected void init(){
    if(!started){started=true;load();}
    if(renaming){
      int x=width/2-150,y=height/2-22;
      renameBox=addRenderableWidget(new EditBox(font,x,y,300,20,Component.literal("server name")));
      if(selected>=0&&selected<servers.size())renameBox.setValue(servers.get(selected)[1]);
      addRenderableWidget(Ui.button("Save name",x,y+28,146,this::saveRename));
      addRenderableWidget(Ui.button("Cancel",x+154,y+28,146,()->{renaming=false;rebuildWidgets();}));
      return;
    }
    off=Math.max(0,Math.min(off,servers.size()-fit()));
    for(int i=off;i<Math.min(servers.size(),off+fit());i++){int n=i;
      addRenderableWidget(Button.builder(Component.literal(servers.get(i)[1]),b->{if(selected==n)join();else{selected=n;rebuildWidgets();}}).bounds(width/2-152,32+(i-off)*36,304,36).build());}
    int x=width/2-183,y=height-54;
    Button j=addRenderableWidget(Ui.button("Join",x,y,70,this::join));
    Button d=addRenderableWidget(Ui.button("Dashboard",x+74,y,80,()->{if(pick())go(new Dash(this));}));
    Button rn=addRenderableWidget(Ui.button("Rename",x+158,y,64,this::rename));
    Button del=addRenderableWidget(Ui.button(deleteArmed.equals(selected>=0&&selected<servers.size()?servers.get(selected)[0]:"")?"Confirm":"Delete",x+226,y,64,this::delete));
    addRenderableWidget(Ui.button("Create",x+294,y,72,()->go(new Ui.Create(this))));
    boolean has=selected>=0&&selected<servers.size();j.active=d.active=rn.active=del.active=has;
    int x2=width/2-154,y2=height-28;
    addRenderableWidget(Ui.button("Settings",x2,y2,100,()->go(new Options(this))));
    addRenderableWidget(Ui.button("Refresh",x2+104,y2,100,()->{selected=-1;deleteArmed="";load();rebuildWidgets();}));
    addRenderableWidget(Ui.button("Back",x2+208,y2,100,this::onClose));
  }
  @Override public void extractRenderState(GuiGraphicsExtractor g){
    super.extractRenderState(g);
    g.text(font,"CraftShare SERVERS",width/2-font.width("CraftShare SERVERS")/2,12,0xFFFFFFFF,true);
    var list=servers;
    for(int i=off;i<Math.min(list.size(),off+fit());i++){
      var sv=list.get(i);int x=width/2-152,y=32+(i-off)*36;
      if(i==selected)g.fill(x-1,y-1,x+305,y+37,0xFFFFFFFF);
      g.fill(x,y,x+304,y+36,0xFF000000);
      g.fill(x+2,y+2,x+34,y+34,0xFF4E7A35);
      g.text(font,sv[1].isEmpty()?"?":sv[1].substring(0,1).toUpperCase(),x+15,y+14,0xFFFFFFFF,true);
      g.text(font,font.plainSubstrByWidth(sv[1],260),x+38,y+4,0xFFFFFFFF,false);
      g.text(font,sv[2],x+38,y+17,sv[2].equals("Online")?0xFF55FF55:0xFF808080,false);
    }
    if(renaming){g.fill(width/2-165,height/2-40,width/2+165,height/2+52,0xEE101923);g.text(font,"RENAME SERVER",width/2-font.width("RENAME SERVER")/2,height/2-36,0xFF47D7C2,true);}
    g.text(font,font.plainSubstrByWidth(note,width-40),width/2-font.width(font.plainSubstrByWidth(note,width-40))/2,height-72,0xFFAAAAAA,false);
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
    @Override public void onClose(){minecraft.gui.setScreen(back);}
  }
}
