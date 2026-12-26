package cs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.*;

public class Ui {
  static void open(Screen s){var mc=Minecraft.getInstance();mc.execute(()->mc.gui.setScreen(s));}
  public static class Status extends Screen {
    private final Screen back; private StringWidget line;
    public Status(Screen back){super(Component.literal("CraftShare"));this.back=back;}
    @Override protected void init(){
      line=addRenderableWidget(new StringWidget(20,height/2-20,width-40,20,Component.literal(Host.last),font));
      addRenderableWidget(Button.builder(Component.literal("Console"),b->open(new Console(this))).bounds(width/2-105,height/2+20,100,20).build());
      addRenderableWidget(Button.builder(Component.literal("Hide"),b->onClose()).bounds(width/2+5,height/2+20,100,20).build());
    }
    @Override public void tick(){line.setMessage(Component.literal(Host.last));}
    @Override public void onClose(){minecraft.gui.setScreen(back);}
  }
  public static class Console extends Screen {
    private final Screen back; private final List<StringWidget> rows=new ArrayList<>(); private EditBox input;
    public Console(Screen back){super(Component.literal("Server console"));this.back=back;}
    @Override protected void init(){
      rows.clear();
      for(int y=10;y<height-40;y+=10)rows.add(addRenderableWidget(new StringWidget(10,y,width-20,10,Component.empty(),font)));
      input=addRenderableWidget(new EditBox(font,10,height-30,width-140,20,Component.literal("command")));
      input.setMaxLength(256);
      addRenderableWidget(Button.builder(Component.literal("Send"),b->{Host.command(input.getValue());input.setValue("");}).bounds(width-125,height-30,55,20).build());
      addRenderableWidget(Button.builder(Component.literal("Back"),b->onClose()).bounds(width-65,height-30,55,20).build());
    }
    @Override public void tick(){
      var lines=Host.lines();
      for(int i=0;i<rows.size();i++){
        int j=lines.size()-rows.size()+i;
        rows.get(i).setMessage(Component.literal(j<0?"":font.plainSubstrByWidth(lines.get(j),width-20)));
      }
    }
    @Override public void onClose(){minecraft.gui.setScreen(back);}
  }
}
