package cs;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import static cs.Ui.button;

public class Hub extends Screen {
  private final Screen back;
  public Hub(Screen back){super(Component.literal("CraftShare"));this.back=back;}
  private void go(Screen s){minecraft.gui.setScreen(s);}
  private void label(String t,int y){addRenderableWidget(new StringWidget(width/2-150,y,300,10,Component.literal(t),font));}
  @Override protected void init(){
    label("CraftShare: your server",20);label(Settings.DOMAIN,40);
    addRenderableWidget(button("Join",width/2-150,56,145,()->Host.join(this,Host.DOMAIN,null)));
    addRenderableWidget(button("Edit",width/2+5,56,145,()->go(new Edit(this))));
    addRenderableWidget(button("Test sign-in",width/2-150,82,300,Net::test));
    status=addRenderableWidget(new StringWidget(width/2-150,108,300,10,Component.literal(Net.result),font));
    addRenderableWidget(button("Install guide",width/2-150,height-52,300,()->go(new Guide(this))));
    addRenderableWidget(button("Back",width/2-150,height-28,300,this::onClose));
  }
  private StringWidget status;
  @Override public void tick(){status.setMessage(Component.literal(Net.result));}
  @Override public void onClose(){go(back);}

  static class Guide extends Screen {
    private final Screen back;
    Guide(Screen back){super(Component.literal("Install guide"));this.back=back;}
    @Override protected void init(){
      String[][] steps={
        {"1. Make a free GitHub account","https://github.com/signup"},
        {"2. Send the owner your username, then accept the invite","https://github.com/notifications"},
        {"3. Press Join. A sign-in code is shown and copied",""},
        {"4. Paste the code on this page and approve","https://github.com/login/device"},
        {"5. Wait. Keep the game open after hosting until Saved",""}};
      int y=16;
      for(var s:steps){
        addRenderableWidget(new StringWidget(20,y,width-40,10,Component.literal(s[0]),font));
        if(!s[1].isEmpty())addRenderableWidget(button("Copy link",20,y+12,100,()->minecraft.keyboardHandler.setClipboard(s[1])));
        y+=36;
      }
      addRenderableWidget(button("Back",width/2-100,height-28,200,this::onClose));
    }
    @Override public void onClose(){minecraft.gui.setScreen(back);}
  }

  static class Edit extends Screen {
    private final Screen back; private int ram=4,mode; private EditBox custom; private String note="";
    private boolean loaded; private String text="";
    Edit(Screen back){super(Component.literal("Server settings"));this.back=back;}
    @Override protected void init(){
      if(!loaded)try{
        var o=Perf.read();ram=o.get("ram").getAsInt();loaded=true;
        if(o.has("flags"))mode=java.util.List.of(Perf.MODES).indexOf(o.get("flags").getAsString());
        if(o.has("custom"))text=o.get("custom").getAsString();
      }catch(Exception e){note="Join this server once first";}
      int x=width/2-150;
      addRenderableWidget(button("RAM: "+ram+" GB (uses "+Perf.megabytes(ram)+" MB)",x,20,300,()->{ram=ram%16+1;redo();}));
      addRenderableWidget(button("Java flags: "+Perf.MODES[mode],x,44,300,()->{mode=(mode+1)%4;redo();}));
      custom=addRenderableWidget(new EditBox(font,x,68,300,20,Component.literal("custom flags")));
      custom.setMaxLength(1000);custom.setValue(text);
      addRenderableWidget(button("Save (host only, applies on restart)",x,92,300,()->{
        if(!Host.hosting||!Admin.op())note="Only an OP who is hosting can save";
        else try{Perf.write(ram,Perf.MODES[mode],custom.getValue());note="Saved. Restart to apply.";}catch(Exception e){note=e.getMessage();}
        redo();
      }));
      addRenderableWidget(button("Gamerules",x,120,145,()->minecraft.gui.setScreen(new Rules(this))));
      addRenderableWidget(button("Console",x+155,120,145,()->minecraft.gui.setScreen(new Ui.Console(this))));
      addRenderableWidget(new StringWidget(x,146,300,10,Component.literal(note),font));
      addRenderableWidget(button("Back",x,height-28,300,this::onClose));
    }
    private void redo(){text=custom.getValue();rebuildWidgets();}
    @Override public void onClose(){minecraft.gui.setScreen(back);}
  }

  static class Rules extends Screen {
    private static final String[] TOGGLES={"keep_inventory","mob_griefing","spawn_mobs","advance_time","advance_weather","pvp","fall_damage","immediate_respawn"};
    private final Screen back; private final boolean[] on=new boolean[TOGGLES.length];
    Rules(Screen back){super(Component.literal("Gamerules"));this.back=back;}
    static void set(String rule,String value){
      if(!Admin.op()){Host.add("Only OPs can change gamerules");return;}
      String c="gamerule "+rule+" "+value;var n=net.minecraft.client.Minecraft.getInstance().getConnection();
      if(Host.hosting)Host.command(c);else if(n!=null)n.sendCommand(c);
    }
    class Slider extends AbstractSliderButton {
      final String rule;final int max;
          Slider(String rule,int max,int y){super(Rules.this.width/2-150,y,240,20,Component.literal(rule),0);this.rule=rule;this.max=max;updateMessage();}
      int number(){return (int)Math.round(value*max);}
      @Override protected void updateMessage(){if(rule!=null)setMessage(Component.literal(rule+": "+number()));}
      @Override protected void applyValue(){}
    }
    @Override protected void init(){
      int x=width/2-150;
      for(int i=0;i<TOGGLES.length;i++){
        int n=i;
        addRenderableWidget(button((on[i]?"[x] ":"[ ] ")+TOGGLES[i],x+(i%2)*155,12+(i/2)*22,145,()->{on[n]=!on[n];set(TOGGLES[n],""+on[n]);rebuildWidgets();}));
      }
      int y=102;
      for(var s:new Slider[]{new Slider("players_sleeping_percentage",100,y),new Slider("random_tick_speed",20,y+24)}){
        addRenderableWidget(s);
        addRenderableWidget(button("Set",x+245,s.getY(),55,()->set(s.rule,""+s.number())));
      }
      var name=addRenderableWidget(new EditBox(font,x,y+52,160,20,Component.literal("rule")));
      var val=addRenderableWidget(new EditBox(font,x+165,y+52,75,20,Component.literal("value")));
      name.setMaxLength(100);
      addRenderableWidget(button("Set",x+245,y+52,55,()->set(name.getValue().trim(),val.getValue().trim())));
      addRenderableWidget(button("Back",x,height-28,300,this::onClose));
    }
    @Override public void onClose(){minecraft.gui.setScreen(back);}
  }
}
