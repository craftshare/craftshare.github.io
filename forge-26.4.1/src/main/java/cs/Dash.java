package cs;
import com.google.gson.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;

public class Dash extends Screen {
  record Row(String left,String right,Runnable go,Runnable view){Row(String l,String r,Runnable g){this(l,r,g,null);}}
  record Spot(int x,int y,int w,String t,int color,boolean row,Button b){}
  private static final int GREY=0xFF354555,BLUE=0xFF1778E5,RED=0xFFB93E51,GREEN=0xFF168C78,ROW=0xFF172532,TAB=1,BG=0xFF0C141D,TEAL=0xFF47D7C2;
  private static final int CARD=0xFF111D28,MUTED=0xFF91A4B5,WHITE=0xFFEAF2F8;
  private static final String[] TABS={"Console","Files","Mods","Settings"};
  private final Screen back; private final List<Spot> spots=new ArrayList<>(); private List<Row> rows=List.of();
  private final Map<String,String> values=new HashMap<>();
  private int tab,off; private String folder="",open,armed="",typed="",editName; private Consumer<String> apply;
  private volatile List<String[]> found=List.of(); private volatile String note=""; private volatile boolean dirty; private boolean asked;
  public Dash(Screen back){super(Component.literal("Server dashboard"));this.back=back;}
  private static boolean canEdit(){return Host.hosting&&Admin.op();}
  private static Path root(){return Host.BASE.resolve("server");}
  private int cw(){return Math.min(width-16,560);}
  private int cx(){return (width-cw())/2;}
  private String tabName(int i){
    if(i==1)return "File Manager";
    if(i==2)try{return plugins(loader())?"Plugins":"Mods";}catch(Exception ignored){return "Mods";}
    return TABS[i];
  }
  private int top(){return tab>=3?136:tab==1?108:92;}
  private int fit(){return Math.max(1,(height-top()-62)/28);}
  private void spot(int x,int y,int w,String t,int color,boolean row,Runnable r){
    spots.add(new Spot(x,y,w,t,color,row,addRenderableWidget(Ui.button(t,x,y,w,r))));
  }
  private void create(boolean dir){
    if(!canEdit()){note=why();redo();return;}
    ask(dir?"new folder name":"new file name","",v->{try{
      Path p=root().resolve(folder).resolve(Path.of(v).getFileName());
      if(dir)Files.createDirectory(p);else Files.createFile(p);
      note="Created "+v;
    }catch(Exception e){note="Could not create "+v;}});
  }
  private static String why(){return Admin.op()?"Press Start to host first. Files are on the host's PC":"Only the server's creator can do that";}
  private void power(String action){if(Host.hosting||Admin.op())Admin.power(action);else note=why();}
  private void redo(){rebuildWidgets();}
  private void show(int n){tab=n;off=0;open=null;apply=null;armed="";typed="";note="";redo();}
  private void command(String c){
    if(Host.hosting){
      if(Admin.op())Host.command(c);else note="Only the server creator can use the host console";
    }else if(minecraft.getConnection()!=null)minecraft.getConnection().sendCommand(c);
    else note="Join the server first";
  }
  private void ask(String name,String value,Consumer<String> done){editName=name;typed=value;apply=done;redo();}
  @Override protected void init(){
    spots.clear();int x=cx(),w=cw(),end=x+w;
    for(int i=0;i<TABS.length;i++){int n=i;int tw=w/4;spot(x+i*tw,54,tw-5,tabName(i),TAB,false,()->show(n));}
    spot(end-184,12,56,"Start",BLUE,false,()->{note="Starting. Watch the Console";Host.startBackground(back);});
    spot(end-124,12,60,"Restart",GREY,false,()->power("restart"));
    spot(end-60,12,60,"Stop",RED,false,()->power("stop"));
    if(tab>=3){
      String[] sub={"Server","Game rules","Performance","CraftShare","Backups"};
      for(int i=0;i<5;i++){int n=i+3;spot(x+i*(w/5),84,w/5-3,sub[i],tab==n?BLUE:GREY,false,()->show(n));}
    }
    try{rows=build();}catch(Exception e){rows=List.of();note="Nothing to show yet. Start the server once";}
    off=Math.max(0,Math.min(off,rows.size()-fit()));
    for(int i=off;i<Math.min(rows.size(),off+fit());i++){
      Row r=rows.get(i);int y=top()+(i-off)*28;
      int side=r.right().isEmpty()?0:54;
      Runnable main=side==0?r.go():r.view();
      spot(x,y,w-side,r.left(),ROW,true,()->{if(main!=null)main.run();});
      if(side>0)spot(end-side,y,side,r.right(),r.right().equals("Install")?GREEN:ROW,true,r.go());
    }
    int y=height-50;
    if(apply!=null||tab==0||tab==2){
      var box=addRenderableWidget(new EditBox(font,x+8,y+6,w-148,12,Component.literal("input")));
      box.setBordered(false);box.setMaxLength(2000);box.setValue(typed);box.setResponder(t->typed=t);
      spot(end-132,y,64,apply!=null?"Save":tab==0?"Send":"Search",BLUE,false,()->{
        if(apply!=null){var a=apply;apply=null;a.accept(typed);typed="";}
        else if(tab==0){if(!typed.isBlank())command(typed.replaceFirst("^/",""));typed="";}
        else search();
        redo();
      });
      spot(end-64,y,64,"Cancel",GREY,false,()->{apply=null;typed="";redo();});
    }
    y=height-24;
    spot(x,y,60,"Back",GREY,false,this::onClose);
    if(tab==0)spot(x+64,y,90,"Copy address",GREY,false,()->{if(Host.address.isEmpty())note="No server running";else{minecraft.keyboardHandler.setClipboard(Host.address);note="Copied "+Host.address;}});
    if(tab==1){
      spot(x+64,y,50,"Up",GREY,false,()->{if(open!=null)open=null;else{int c=folder.lastIndexOf('/');folder=c<0?"":folder.substring(0,c);}off=0;apply=null;redo();});
      spot(x+118,y,80,"Open on PC",GREY,false,this::explore);
      spot(end-164,y,90,"New folder",GREY,false,()->create(true));
      spot(end-70,y,70,"New file",BLUE,false,()->create(false));
    }
  }
  private List<Row> build() throws Exception {
    var out=new ArrayList<Row>();
    if(tab==1){
      if(open!=null){
        Path f=root().resolve(open);var lines=Files.readAllLines(f);
        for(int i=0;i<lines.size();i++){int n=i;out.add(new Row(lines.get(i),"",()->{
          if(!canEdit()){note=why();return;}
          ask("line "+(n+1),lines.get(n),v->{try{lines.set(n,v);Files.write(f,lines);note="Saved. Restart to apply";}catch(Exception e){note=e.getMessage();}});
        }));}
        out.add(new Row("+ Add line","",()->{
          if(!canEdit()){note=why();return;}
          ask("a new line","",v->{try{lines.add(v);Files.write(f,lines);}catch(Exception e){note=e.getMessage();}});
        }));
      }else try(var list=Files.list(root().resolve(folder))){
        for(Path p:list.sorted(Comparator.comparing((Path p)->!Files.isDirectory(p)).thenComparing(p->p.getFileName().toString(),String.CASE_INSENSITIVE_ORDER)).toList()){
          String n=p.getFileName().toString(),rel=folder.isEmpty()?n:folder+"/"+n;
          if(Files.isDirectory(p))out.add(new Row(n+"/","",()->{folder=rel;off=0;redo();}));
          else{
            Runnable view=n.matches(".*\\.(properties|json|txt|yml|yaml|toml|cfg|conf|log)")&&Files.size(p)<500000?()->{open=rel;off=0;redo();}:null;
            out.add(new Row(n+"  ("+Files.size(p)/1024+" KB)",armed.equals(rel)?"Sure?":"Delete",()->remove(p,rel),view));
          }
        }
      }
    }else if(tab==2){
      Path d=root().resolve(plugins(loader())?"plugins":"mods");
      if(Files.isDirectory(d))try(var list=Files.list(d)){for(Path p:list.filter(Files::isRegularFile).sorted().toList()){String n=p.getFileName().toString();out.add(new Row(n,armed.equals(n)?"Sure?":"Delete",()->remove(p,n)));}}
      for(var m:found)out.add(new Row(m[1],"Install",()->install(m[0],m[1])));
    }else if(tab==5){
      var o=Perf.read();int ram=o.get("ram").getAsInt();String mode=o.has("flags")?o.get("flags").getAsString():"aikar";
      out.add(new Row("RAM: "+ram+" GB (click to change)","",()->perf(ram%16+1,mode)));
      out.add(new Row("Java flags: "+mode+" (click to change)","",()->perf(ram,Perf.MODES[(List.of(Perf.MODES).indexOf(mode)+1)%3])));
    }else if(tab==3){
      boolean bedrock=Files.exists(root().resolve("craftshare-server.json"))&&JsonParser.parseString(Files.readString(root().resolve("craftshare-server.json"))).getAsJsonObject().has("bedrock")&&JsonParser.parseString(Files.readString(root().resolve("craftshare-server.json"))).getAsJsonObject().get("bedrock").getAsBoolean();
      out.add(new Row("Bedrock compatibility: "+(bedrock?"ON":"OFF"),"",()->{
        if(!Admin.op()){note="Only the server owner can change Bedrock compatibility";return;}
        note="Saving Bedrock compatibility...";
        new Thread(()->{try{Admin.setBedrock(Host.server,!bedrock);note="Bedrock compatibility saved. Restart the server to apply it.";}catch(Exception e){note="Bedrock update failed: "+e.getMessage();}dirty=true;},"craftshare-bedrock-dashboard").start();
      }));
      Path f=root().resolve("server.properties");var lines=Files.readAllLines(f);
      for(int i=0;i<lines.size();i++){
        int n=i,eq=lines.get(i).indexOf('=');if(eq<0||lines.get(i).startsWith("#"))continue;
        String k=lines.get(i).substring(0,eq),v=lines.get(i).substring(eq+1);
        Consumer<String> set=s->{if(!canEdit()){note=why();return;}try{lines.set(n,k+"="+s);Files.write(f,lines);note="Saved. Restart to apply";}catch(Exception e){note=e.getMessage();}};
        out.add(new Row(k+": "+v,"",()->{if(v.equals("true")||v.equals("false")){set.accept(v.equals("true")?"false":"true");redo();}else ask(k,v,set);}));
      }
    }else if(tab==6){
      int idle=Extras.idleMinutes();
      out.add(new Row("Keep running after you leave: "+Host.keep(),"",()->{Host.toggleKeep();redo();}));
      out.add(new Row("Stop when empty: "+(idle==0?"never":idle+" min"),"",()->{Extras.set("idle",String.valueOf(idle==0?10:idle==10?30:idle==30?60:0));redo();}));
      out.add(new Row("Join and leave notifications: "+Extras.get("notify").equals("true"),"",()->{Extras.set("notify",String.valueOf(!Extras.get("notify").equals("true")));redo();}));
      out.add(new Row("Start this server with the game: "+Extras.get("auto").equals(Host.server),"",()->{Extras.set("auto",Extras.get("auto").equals(Host.server)?"":Host.server);redo();}));
    }else if(tab==7){
      for(Path p:Extras.backups()){
        String n=p.getFileName().toString();
        out.add(new Row(n.replace(".zip",""),"Restore",()->{
          if(!Admin.op()){note=why();return;}
          try{Files.writeString(Host.BASE.resolve("restore"),n);note="Press Stop, then Start, to restore";}catch(Exception e){note=e.getMessage();}
        }));
      }
      if(out.isEmpty())note="A backup is made each time you start the server";
    }else if(tab==4){
      var g=gamerules();
      if(g==null){note="Join the server to see gamerules";return out;}
      var nodes=g.getChildren().stream().filter(n->!n.getName().startsWith("minecraft:")||g.getChild(n.getName().substring(10))==null).sorted(Comparator.comparing(n->n.getName())).toList();
      if(!asked){asked=true;for(var n:nodes)command("gamerule "+n.getName());}
      for(var n:nodes){
        String r=n.getName(),key=r.replace("minecraft:",""),v=values.getOrDefault(key,"?");
        boolean bool=n.getChildren().stream().anyMatch(a->a instanceof com.mojang.brigadier.tree.ArgumentCommandNode<?,?> arg&&arg.getType() instanceof com.mojang.brigadier.arguments.BoolArgumentType);
        Consumer<String> set=s->{values.put(key,s);command("gamerule "+r+" "+s);};
        out.add(new Row(key+": "+v,"",()->{if(bool){set.accept(v.equals("true")?"false":"true");redo();}else ask(key,v.equals("?")?"":v,set);}));
      }
    }
    return out;
  }
  @SuppressWarnings("unchecked")
  private com.mojang.brigadier.tree.CommandNode<Object> gamerules() throws Exception {
    var c=minecraft.getConnection();if(c==null)return null;
    for(var f:c.getClass().getDeclaredFields())if(f.getType()==com.mojang.brigadier.CommandDispatcher.class){
      f.setAccessible(true);return ((com.mojang.brigadier.CommandDispatcher<Object>)f.get(c)).getRoot().getChild("gamerule");
    }
    return null;
  }
  private void remove(Path p,String id){
    if(!canEdit()){note=why();return;}
    if(!armed.equals(id))armed=id;else try{Files.delete(p);armed="";}catch(Exception e){note=e.getMessage();}
    redo();
  }
  private void perf(int ram,String mode){
    if(!canEdit()){note=why();return;}
    try{Perf.write(ram,mode,"");note="Saved. Restart to apply";}catch(Exception e){note=e.getMessage();}
    redo();
  }
  private void explore(){
    String os=System.getProperty("os.name");
    try{new ProcessBuilder(os.startsWith("Windows")?"explorer":os.startsWith("Mac")?"open":"xdg-open",root().resolve(folder).toString()).start();}catch(Exception e){note=e.getMessage();}
  }
  private static String loader() throws Exception {return Perf.read().get("loader").getAsString();}
  private static boolean plugins(String l){return List.of("paper","purpur","spigot","bukkit").contains(l);}
  private static String enc(String s){return java.net.URLEncoder.encode(s,java.nio.charset.StandardCharsets.UTF_8);}
  private void search(){
    String query=typed;note="Searching...";
    new Thread(()->{try{
      var hits=Host.json("https://api.modrinth.com/v2/search?limit=20&query="+enc(query)+"&facets="+enc("[[\"versions:"+Host.V+"\"],[\"categories:"+loader()+"\"],[\"server_side!=unsupported\"]]")).getAsJsonObject().getAsJsonArray("hits");
      var out=new ArrayList<String[]>();
      for(var h:hits){var o=h.getAsJsonObject();out.add(new String[]{o.get("project_id").getAsString(),o.get("title").getAsString()});}
      found=out;note=out.isEmpty()?"Nothing found":"";
    }catch(Exception e){note="Search failed: "+e.getMessage();}dirty=true;}).start();
  }
  private void install(String id,String title){
    if(!canEdit()){note=why();return;}
    note="Downloading "+title+"...";
    new Thread(()->{try{
      String l=loader();
      var v=Host.json("https://api.modrinth.com/v2/project/"+id+"/version?loaders="+enc("[\""+l+"\"]")+"&game_versions="+enc("[\""+Host.V+"\"]")).getAsJsonArray();
      var file=v.get(0).getAsJsonObject().getAsJsonArray("files").get(0).getAsJsonObject();
      Path d=root().resolve(plugins(l)?"plugins":"mods");Files.createDirectories(d);
      Host.download(file.get("url").getAsString(),d.resolve(Path.of(file.get("filename").getAsString()).getFileName()));
      note="Installed "+title+". Add anything it requires, then Restart";
    }catch(Exception e){note="Install failed: "+e.getMessage();}dirty=true;}).start();
  }
  @Override public void onFilesDrop(List<Path> files){
    if(!canEdit()||(tab!=1&&tab!=2)){note=why();return;}
    for(Path p:files)try{
      if(tab==2)Admin.addJar(p);else Files.copy(p,root().resolve(folder).resolve(p.getFileName()),StandardCopyOption.REPLACE_EXISTING);
      note="Added "+p.getFileName();
    }catch(Exception e){note=e.getMessage();}
    redo();
  }
  @Override public boolean mouseScrolled(double mx,double my,double sx,double sy){
    off=Math.max(0,off+(int)Math.signum(sy)*(tab==0?3:-3));
    if(tab!=0)redo();
    return true;
  }
  @Override public void tick(){
    if(dirty){dirty=false;redo();}
    if(tab==4){
      boolean changed=false;var rule=java.util.regex.Pattern.compile("Gamerule (\\S+) is currently set to: (\\S+)");
      for(String l:Host.lines()){var m=rule.matcher(l);if(m.find()&&values.putIfAbsent(m.group(1).replace("minecraft:",""),m.group(2))==null)changed=true;}
      if(changed)redo();
    }
  }
  @Override public void extractRenderState(GuiGraphicsExtractor g){
    int x=cx(),w=cw(),end=x+w;
    g.fill(0,0,width,height,BG);
    g.fill(0,0,width,50,0xFF111C27);g.fill(0,49,width,50,0xFF1D2D3A);
    g.fill(0,50,width,82,0xFF0F1923);g.fill(x,50,end,82,0xFF101B25);
    g.fill(x,top()-8,end,height-48,CARD);
    g.fill(x,top()-8,x+3,height-48,0xFF223444);
    if(apply!=null||tab==0||tab==2){g.fill(x+8,height-48,end-136,height-28,0xFF0B131B);g.fill(x+8,height-29,end-136,height-28,TEAL);}
    super.extractRenderState(g);
    g.text(font,"CRAFTSHARE",x+2,8,WHITE,true);
    g.text(font,"SERVER CONTROL",x+2,25,MUTED,false);
    g.fill(x+2,39,x+8,45,Host.hosting?0xFF50D6A2:0xFF8192A1);
    g.text(font,Host.hosting?"HOST ONLINE":"HOST OFFLINE",x+12,38,Host.hosting?0xFF8DE8BD:MUTED,false);
    for(var s:spots){
      boolean over=s.b().isHovered();
      if(s.color()==TAB){
        boolean on=s.t().equals(tabName(Math.min(tab,3)));
        g.fill(s.x(),s.y(),s.x()+s.w(),s.y()+28,over?0xFF1A2A37:0xFF111C27);
        int iy=s.y()+8,ix=s.x()+Math.max(10,(s.w()-font.width(s.t())-20)/2);
        drawIcon(g,s.t(),ix,iy,on?TEAL:MUTED);
        g.text(font,s.t(),ix+18,s.y()+10,on?WHITE:MUTED,false);
        if(on){g.fill(s.x()+10,s.y()+26,s.x()+s.w()-10,s.y()+28,TEAL);g.fill(s.x()+10,s.y()+26,s.x()+s.w()-10,s.y()+27,0xFFB0FFF0);}
        continue;
      }
      if(!s.row()){
        int h=s.y()>=84&&tab>=3?24:22;
        g.fill(s.x(),s.y(),s.x()+s.w(),s.y()+h,s.color());
        g.fill(s.x(),s.y()+h-1,s.x()+s.w(),s.y()+h,s.color()==BLUE?TEAL:0xFF263746);
        if(over)g.fill(s.x(),s.y(),s.x()+s.w(),s.y()+h,0x20FFFFFF);
        g.text(font,s.t(),s.x()+(s.w()-font.width(s.t()))/2,s.y()+(h-9)/2,WHITE,false);
        continue;
      }
      g.fill(s.x()+5,s.y()+2,s.x()+s.w()-5,s.y()+26,over?0xFF1D3040:s.color()==GREEN?0xFF15352F:ROW);
      g.fill(s.x()+5,s.y()+25,s.x()+s.w()-5,s.y()+26,0xFF20313E);
      String name=s.t(),value="";int vc=MUTED,nc=name.equals("Delete")||name.equals("Sure?")?0xFFFF8A8A:WHITE,left=12;
      boolean main=s.x()==x;
      if(main&&open==null){
        int cut=tab==1?name.lastIndexOf("  ("):tab>=3?name.indexOf(": "):-1;
        if(cut>0){value=name.substring(cut+2).replace("(","").replace(")","").trim();name=name.substring(0,cut);}
        if(tab==3||tab==4){name=name.replace('-',' ').replace('_',' ');name=Character.toUpperCase(name.charAt(0))+name.substring(1);}
        if(value.equals("true")){value="ON";vc=0xFF5BE584;}else if(value.equals("false")){value="OFF";vc=0xFFFF8A8A;}
        if(tab==1){
          left=32;int ix=s.x()+15,iy=s.y()+8;
          if(name.endsWith("/")){name=name.substring(0,name.length()-1);drawIcon(g,"Folder",ix,iy,0xFFFFC96B);}
          else drawIcon(g,"File",ix,iy,0xFF8FB5D1);
        }
      }
      int vw=value.isEmpty()?0:Math.min(font.width(value),s.w()/2);
      g.text(font,font.plainSubstrByWidth(name,s.w()-vw-left-14),s.x()+left,s.y()+7,nc,false);
      if(vw>0)g.text(font,font.plainSubstrByWidth(value,vw),s.x()+s.w()-vw-16,s.y()+10,vc,false);
    }
    if(tab==1){
      String crumb="SERVER FILES   /   "+(open!=null?open:folder).replace("/","   /   ");
      g.text(font,font.plainSubstrByWidth(crumb,w-24),x+14,top()-22,0xFFB7C9D7,false);
    }
    if(tab==0){
      var lines=Host.lines();int n=Math.max(1,(height-112)/11);
      off=Math.max(0,Math.min(off,lines.size()-n));
      int last=lines.size()-off,first=Math.max(0,last-n);
      for(int i=first;i<last;i++){
        String l=lines.get(i);
        g.text(font,font.plainSubstrByWidth(l,w-24),x+14,top()+8+(i-first)*11,l.contains("ERROR")?0xFFFF8A8A:l.contains("WARN")?0xFFFFD666:0xFFE4E7EB,false);
      }
    }
    String msg=apply!=null?"Editing "+editName:String.valueOf(note==null?"Something went wrong":note);
    g.text(font,font.plainSubstrByWidth(msg,w-300),x+96,36,0xFFFFD666,false);
  }
  private static void drawIcon(GuiGraphicsExtractor g,String label,int x,int y,int c){
    if(label.equals("Console")){g.fill(x,y+1,x+13,y+12,c);g.fill(x+1,y+2,x+12,y+10,0xFF15222D);g.fill(x+3,y+4,x+5,y+6,c);g.fill(x+5,y+6,x+7,y+8,c);g.fill(x+8,y+8,x+11,y+9,c);}
    else if(label.equals("File Manager")||label.equals("Folder")){g.fill(x+1,y+2,x+6,y+5,c);g.fill(x+1,y+4,x+13,y+12,c);g.fill(x+2,y+5,x+12,y+10,0xFF24313A);}
    else if(label.equals("Mods")||label.equals("Plugins")){g.fill(x+5,y,x+9,y+13,c);g.fill(x,y+5,x+14,y+9,c);g.fill(x+2,y+2,x+5,y+5,c);g.fill(x+9,y+9,x+12,y+12,c);}
    else if(label.equals("Settings")){g.fill(x+5,y,x+9,y+13,c);g.fill(x,y+5,x+14,y+9,c);g.fill(x+3,y+3,x+11,y+11,0xFF15222D);g.fill(x+5,y+5,x+9,y+9,c);}
    else if(label.equals("File")){g.fill(x+2,y,x+10,y+13,c);g.fill(x+4,y+3,x+8,y+4,0xFF253440);g.fill(x+4,y+6,x+8,y+7,0xFF253440);g.fill(x+4,y+9,x+8,y+10,0xFF253440);}
  }
  @Override public void onClose(){minecraft.gui.setScreen(back);}
}
