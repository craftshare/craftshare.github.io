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
  private void go(Screen s){minecraft.gui.setScreen(s);}
  static Button tip(Button b,String t){b.setTooltip(Tooltip.create(Component.literal(t)));return b;}
  private int cardW(){return Math.min(400,width-32);}
  private int cardX(){return (width-cardW())/2;}
  private int fit(){return Math.max(1,(height-168)/64);}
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
  private void options(){if(selected<0||selected>=servers.size())return;go(new Ui.ServerOptions(this,servers.get(selected)[0],servers.get(selected)[1]));}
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
    int cardX=cardX(),cardW=cardW();
    for(int i=off;i<Math.min(servers.size(),off+fit());i++){int n=i;
      addRenderableWidget(Button.builder(Component.empty(),b->{if(selected==n)join();else{selected=n;deleteArmed="";rebuildWidgets();}}).bounds(cardX,50+(i-off)*64,cardW,56).build());}
    boolean compact=width<500;int x=compact?(width-332)/2:width/2-221,y=height-54;
    int wJoin=compact?48:70,wDash=compact?54:80,wOptions=compact?58:70,wRename=compact?56:64,wDelete=compact?44:64,wCreate=compact?50:72;
    Button j=addRenderableWidget(Ui.button("Join",x,y,wJoin,this::join));
    Button d=addRenderableWidget(Ui.button(compact?"Dash":"Dashboard",x+wJoin+4,y,wDash,()->{if(pick())go(new Dash(this));}));
    Button opt=addRenderableWidget(Ui.button("Options",x+wJoin+wDash+8,y,wOptions,this::options));
    Button rn=addRenderableWidget(Ui.button("Rename",x+wJoin+wDash+wOptions+12,y,wRename,this::rename));
    Button del=addRenderableWidget(Ui.button(deleteArmed.equals(selected>=0&&selected<servers.size()?servers.get(selected)[0]:"")?"Confirm":compact?"Del":"Delete",x+wJoin+wDash+wOptions+wRename+16,y,wDelete,this::delete));
    addRenderableWidget(Ui.button("Create",x+wJoin+wDash+wOptions+wRename+wDelete+20,y,wCreate,()->go(new Ui.Create(this))));
    boolean has=selected>=0&&selected<servers.size();j.active=d.active=opt.active=rn.active=del.active=has;
    int x2=width/2-154,y2=height-28;
    addRenderableWidget(Ui.button("Settings",x2,y2,100,()->go(new Options(this))));
    addRenderableWidget(Ui.button("Refresh",x2+104,y2,100,()->{selected=-1;deleteArmed="";load();rebuildWidgets();}));
    addRenderableWidget(Ui.button("Back",x2+208,y2,100,this::onClose));
  }
  @Override public void extractRenderState(GuiGraphicsExtractor g){
    g.fill(0,0,width,height,0xFF0B131B);g.fill(0,0,width,42,0xFF111D28);g.fill(0,41,width,42,0xFF263746);
    if(renaming){g.fill(0,0,width,height,0x99000000);g.fill(width/2-172,height/2-56,width/2+172,height/2+62,0xFF111D28);}
    super.extractRenderState(g);
    g.text(font,"CRAFTSHARE",width/2-font.width("CRAFTSHARE")/2,8,0xFFEAF2F8,true);
    g.text(font,"SHARED SERVERS",width/2-font.width("SHARED SERVERS")/2,25,0xFF91A4B5,false);
    var list=servers;
    for(int i=off;i<Math.min(list.size(),off+fit());i++){
      var sv=list.get(i);int x=cardX(),w=cardW(),y=50+(i-off)*64;
      boolean online=sv[2].equals("Online"),offline=sv[2].startsWith("Offline");g.fill(x,y,x+w,y+56,i==selected?0xFF1B3340:0xFF141E28);
      g.fill(x,y,x+3,y+56,i==selected?0xFF47D7C2:0xFF263746);
      g.fill(x+7,y+4,x+55,y+52,0xFF243746);g.fill(x+10,y+8,x+52,y+48,0xFF1B2A36);
      g.fill(x+15,y+13,x+47,y+21,0xFF376477);g.fill(x+15,y+25,x+47,y+33,0xFF376477);g.fill(x+15,y+37,x+47,y+43,0xFF376477);
      g.fill(x+18,y+16,x+21,y+19,0xFF70D6A2);g.fill(x+18,y+28,x+21,y+31,online?0xFF70D6A2:0xFF738392);g.fill(x+18,y+39,x+21,y+42,0xFF738392);
      g.text(font,"Minecraft Server",x+64,y+5,0xFF91A4B5,false);
      g.text(font,font.plainSubstrByWidth(sv[1],w-165),x+64,y+19,0xFFEAF2F8,true);
      int statusColor=online?0xFF71D6A2:offline?0xFF91A4B5:0xFFFFC96B;
      String detail=online?"Online  •  Select to join":offline?"Offline  •  Select to start":sv[2];
      g.text(font,detail,x+64,y+39,statusColor,false);
      String state=online?"ONLINE":offline?"OFFLINE":"CHECKING";g.text(font,state,x+w-82,y+9,statusColor,true);
      int bx=x+w-28,by=y+31;for(int h=0;h<4;h++){int bh=4+h*3;g.fill(bx+h*5,by+12-bh,bx+h*5+3,by+12,online?0xFF55D987:offline?0xFF526170:0xFFFFC96B);}
    }
    if(renaming)g.text(font,"RENAME SERVER",width/2-font.width("RENAME SERVER")/2,height/2-48,0xFF47D7C2,true);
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
        String[] lines={"JOIN: get the group link from its owner,","paste it in Settings and press Join group.","The owner then adds your username.","CREATE: you need free GitHub and Cloudflare","accounts. Press Copy setup guide in Settings.","Only join people you trust: their server","plugins and mods run on your PC."};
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
