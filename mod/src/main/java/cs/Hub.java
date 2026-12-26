package cs;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class Hub extends Screen {
  private final Screen back; private Button row, pencil; private boolean selected;
  public Hub(Screen back){super(Component.literal("CraftShare"));this.back=back;}
  private void go(Screen s){minecraft.gui.setScreen(s);}
  static Button tip(Button b,String t){b.setTooltip(Tooltip.create(Component.literal(t)));return b;}
  @Override protected void init(){
    int x=width/2-155,y=height-52;
    addRenderableWidget(new StringWidget(width/2-60,12,120,10,Component.literal("CraftShare servers"),font));
    row=addRenderableWidget(Ui.button((selected?"> ":"")+Settings.DOMAIN,x,40,286,()->{selected=true;rebuildWidgets();}));
    pencil=addRenderableWidget(tip(Ui.button("\u270e",x+290,40,20,()->go(new Dash(this))),"Edit this server: console, settings, files and mods"));
    Button join=addRenderableWidget(Ui.button("Join Server",x,y,100,()->Host.join(this,Host.DOMAIN,null)));
    join.active=selected;
    addRenderableWidget(tip(Ui.button("Create Server",x+105,y,100,()->go(new Ui.Create(this))),"Make your server. For now there is one per repository"));
    Button request=addRenderableWidget(tip(Ui.button("Request Access",x+210,y,100,()->{}),"Coming with online servers"));
    request.active=false;
    addRenderableWidget(Ui.button("Back",x+105,y+24,100,this::onClose));
    addRenderableWidget(tip(Ui.button("\u2699",x-24,y+24,20,()->go(new Options(this))),"CraftShare settings and install guide"));
  }
  @Override public void tick(){pencil.setX(row.isHovered()||pencil.isHovered()||selected?width/2+135:-100);}
  @Override public void onClose(){go(back);}

  static class Options extends Screen {
    private final Screen back; private boolean guide; private StringWidget status;
    Options(Screen back){super(Component.literal("Settings"));this.back=back;}
    @Override protected void init(){
      int x=width/2-150;
      addRenderableWidget(Ui.button(guide?"Show settings":"Show install guide",x,8,300,()->{guide=!guide;rebuildWidgets();}));
      status=null;
      if(guide){
        String[] lines={"Owner, once:","Keep your GitHub data repo and Pages site set up.","Invite each friend to the data repo with Write access.",
          "Friends:","Install Fabric 26.4.1, CraftShare and Mod Menu.","Accept the GitHub invite (link below).","Multiplayer > CraftShare > click server > Join.",
          "First time: enter the copied code (link below).","After hosting, wait for Saved before closing."};
        for(int i=0;i<lines.length;i++)addRenderableWidget(new StringWidget(x,34+i*12,300,10,Component.literal(lines[i]),font));
        addRenderableWidget(Ui.button("Copy invite link",x,146,145,()->minecraft.keyboardHandler.setClipboard("https://github.com/notifications")));
        addRenderableWidget(Ui.button("Copy code link",x+155,146,145,()->minecraft.keyboardHandler.setClipboard("https://github.com/login/device")));
      }else{
        addRenderableWidget(Hub.tip(Ui.button("Test online sign-in",x,34,300,Net::test),"Checks your Minecraft account with the CraftShare service"));
        status=addRenderableWidget(new StringWidget(x,60,300,10,Component.literal(Net.result),font));
      }
      addRenderableWidget(Ui.button("Back",x,height-28,300,this::onClose));
    }
    @Override public void tick(){if(status!=null)status.setMessage(Component.literal(Net.result));}
    @Override public void onClose(){minecraft.gui.setScreen(back);}
  }
}
