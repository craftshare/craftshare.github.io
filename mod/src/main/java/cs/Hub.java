package cs;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class Hub extends Screen {
  private final Screen back; private Button pencil; private int selected=-1, edit;
  private final java.util.List<Button> rows=new java.util.ArrayList<>();
  private volatile java.util.List<String[]> servers=java.util.List.of(); private volatile boolean dirty, started; private volatile String note="Loading...";
  public Hub(Screen back){super(Component.literal("CraftShare"));this.back=back;}
  private void load(){
    new Thread(()->{try{
      Host.login();Host.repo="";
      var out=new java.util.ArrayList<String[]>();
      for(var e:Host.json(Host.API+"/releases?per_page=50").getAsJsonArray()){
        var o=e.getAsJsonObject();String tag=o.get("tag_name").getAsString();
        if(tag.startsWith("state"))out.add(new String[]{tag,o.get("name").isJsonNull()?tag:o.get("name").getAsString()});
      }
      servers=out;note=out.isEmpty()?"No servers yet. Press Create Server":"";
    }catch(Exception e){note="Error: "+e.getMessage();}dirty=true;}).start();
  }
  private boolean pick(int i){
    if(Host.select(servers.get(i)[0]))return true;
    note="Stop your current server first";dirty=true;return false;
  }
  private void go(Screen s){minecraft.gui.setScreen(s);}
  static Button tip(Button b,String t){b.setTooltip(Tooltip.create(Component.literal(t)));return b;}
  @Override protected void init(){
    int x=width/2-155,y=height-52;
    addRenderableWidget(new StringWidget(width/2-60,12,120,10,Component.literal("CraftShare servers"),font));
    if(!started){started=true;load();}
    rows.clear();var list=servers;
    for(int i=0;i<list.size()&&40+i*22<height-76;i++){int n=i;
      rows.add(addRenderableWidget(Ui.button((selected==n?"> ":"")+list.get(n)[1],x,40+n*22,290,()->{selected=n;rebuildWidgets();})));}
    addRenderableWidget(new StringWidget(x,height-66,310,10,Component.literal(note),font));
    pencil=addRenderableWidget(tip(Ui.button("\u270e",-100,40,20,()->{if(pick(edit))go(new Dash(this));}),"Edit this server"));
    Button join=addRenderableWidget(Ui.button("Join Server",x,y,100,()->{if(pick(selected))Host.join(this,Host.DOMAIN,null);}));
    join.active=selected>=0&&selected<rows.size();
    addRenderableWidget(tip(Ui.button("Create Server",x+105,y,100,()->go(new Ui.Create(this))),"Make a new server"));
    Button request=addRenderableWidget(tip(Ui.button("Request Access",x+210,y,100,()->{}),"Coming with online servers"));
    request.active=false;
    addRenderableWidget(Ui.button("Back",x+105,y+24,100,this::onClose));
    addRenderableWidget(tip(Ui.button("\u2699",x-24,y+24,20,()->go(new Options(this))),"CraftShare settings and install guide"));
  }
  @Override public void tick(){
    if(dirty){dirty=false;rebuildWidgets();return;}
    if(!pencil.isHovered()){edit=selected;for(int i=0;i<rows.size();i++)if(rows.get(i).isHovered())edit=i;}
    boolean show=edit>=0&&edit<rows.size();
    pencil.setX(show?width/2+135:-100);if(show)pencil.setY(40+edit*22);
  }
  @Override public void onClose(){go(back);}

  static class Options extends Screen {
    private final Screen back; private boolean guide; private StringWidget status;
    Options(Screen back){super(Component.literal("Settings"));this.back=back;}
    @Override protected void init(){
      int x=width/2-150;
      addRenderableWidget(Ui.button(guide?"Show settings":"Show install guide",x,8,300,()->{guide=!guide;rebuildWidgets();}));
      status=null;
      if(guide){
        String[] lines={"Friends need no GitHub account.","1. Install Fabric 26.4.1, CraftShare and Mod Menu.","2. Create a server, or give its owner your username.",
          "3. Multiplayer > CraftShare > click server > Join.","If nobody is hosting, your PC hosts.","After hosting, wait for Saved before closing."};
        for(int i=0;i<lines.length;i++)addRenderableWidget(new StringWidget(x,34+i*12,300,10,Component.literal(lines[i]),font));
      }else{
        addRenderableWidget(Hub.tip(Ui.button("Sign in / copy my ID",x,34,300,Net::test),"Checks your Minecraft account with the CraftShare service"));
        var name=addRenderableWidget(new EditBox(font,x,84,160,20,Component.literal("username")));
        addRenderableWidget(Hub.tip(Ui.button("Add",x+165,84,65,()->Net.allow(name.getValue().trim(),false)),"Let this player use the server you selected in the list"));
        addRenderableWidget(Ui.button("Remove",x+235,84,65,()->Net.allow(name.getValue().trim(),true)));
        status=addRenderableWidget(new StringWidget(x,60,300,10,Component.literal(Net.result),font));
      }
      addRenderableWidget(Ui.button("Back",x,height-28,300,this::onClose));
    }
    @Override public void tick(){if(status!=null)status.setMessage(Component.literal(Net.result));}
    @Override public void onClose(){minecraft.gui.setScreen(back);}
  }
}
