package cs;
import com.google.gson.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;

public class Dash extends Screen {
  record Row(String left,String right,Runnable go,Runnable view){Row(String l,String r,Runnable g){this(l,r,g,null);}}
  record Spot(int x,int y,int w,String t,int color,boolean row,Button b){}
  private static final int GREY=0xFF303643,BLUE=0xFF2F6FE0,RED=0xFFC93C3C,GREEN=0xFF2E8B57,ROW=0xFF262B36;
  private static final String[] TABS={"Console","Files","Mods","Settings"};
  private final Screen back; private final List<Spot> spots=new ArrayList<>(); private List<Row> rows=List.of();
  private final Map<String,String> values=new HashMap<>();
  private int tab,off; private String folder="",open,armed="",typed="",editName; private Consumer<String> apply;
  private volatile List<String[]> found=List.of(); private volatile String note=""; private volatile boolean dirty; private boolean asked;
  public Dash(Screen back){super(Component.literal("Server dashboard"));this.back=back;}
  private static boolean canEdit(){return Host.hosting&&Admin.op();}
  private static Path root(){return Host.BASE.resolve("server");}
  private int left(){return Math.max(8,width/2-260);}
  private int wide(){return width-left()*2;}
  private int cx(){return left()+96;}
  private int cw(){return wide()-96;}
  private int top(){return tab>=3?56:32;}
  private int fit(){return Math.max(1,(height-top()-56)/22);}
  private void spot(int x,int y,int w,String t,int color,boolean row,Runnable r){
    spots.add(new Spot(x,y,w,t,color,row,addRenderableWidget(Ui.button(t,x,y,w,r))));
  }
  private void redo(){rebuildWidgets();}
  private void show(int n){tab=n;off=0;open=null;apply=null;armed="";typed="";note="";redo();}
  private void command(String c){
    if(!Admin.op())note="Only OPs can do that";
    else if(Host.hosting)Host.command(c);
    else if(minecraft.getConnection()!=null)minecraft.getConnection().sendCommand(c);
    else note="Join the server first";
  }
  private void ask(String name,String value,Consumer<String> done){editName=name;typed=value;apply=done;redo();}
  @Override protected void init(){
    spots.clear();int x=cx(),w=cw(),end=left()+wide();
    for(int i=0;i<TABS.length;i++){int n=i;spot(left(),32+i*24,90,TABS[i],i==Math.min(tab,3)?BLUE:GREY,false,()->show(n));}
    spot(end-188,4,60,"Start",GREEN,false,()->{if(minecraft.getConnection()==null)Host.join(back,Host.DOMAIN,null);});
    spot(end-124,4,60,"Restart",GREY,false,()->Admin.power("restart"));
    spot(end-60,4,60,"Stop",RED,false,()->Admin.power("stop"));
    if(tab>=3){
      String[] sub={"Server","Game rules","Performance"};
      for(int i=0;i<3;i++){int n=i+3;spot(x+i*(w/3),32,w/3-2,sub[i],tab==n?BLUE:GREY,false,()->show(n));}
    }
    try{rows=build();}catch(Exception e){rows=List.of();note="Nothing to show yet. Start the server once";}
    off=Math.max(0,Math.min(off,rows.size()-fit()));
    for(int i=off;i<Math.min(rows.size(),off+fit());i++){
      Row r=rows.get(i);int y=top()+(i-off)*22;
      int side=r.right().isEmpty()?0:66;
      Runnable main=side==0?r.go():r.view();
      spot(x,y,w-side,r.left(),ROW,true,()->{if(main!=null)main.run();});
      if(side>0)spot(end-64,y,64,r.right(),r.right().equals("Install")?GREEN:RED,false,r.go());
    }
    int y=height-50;
    if(apply!=null||tab==0||tab==2){
      var box=addRenderableWidget(new EditBox(font,x,y,w-136,20,Component.literal("input")));
      box.setMaxLength(2000);box.setValue(typed);box.setResponder(t->typed=t);
      spot(end-132,y,64,apply!=null?"Save":tab==0?"Send":"Search",BLUE,false,()->{
        if(apply!=null){var a=apply;apply=null;a.accept(typed);typed="";}
        else if(tab==0){if(!typed.isBlank())command(typed.replaceFirst("^/",""));typed="";}
        else search();
        redo();
      });
      spot(end-64,y,64,"Cancel",GREY,false,()->{apply=null;typed="";redo();});
    }
    y=height-26;
    if(tab==1){
      spot(x,y,64,"Up",GREY,false,()->{if(open!=null)open=null;else{int c=folder.lastIndexOf('/');folder=c<0?"":folder.substring(0,c);}off=0;apply=null;redo();});
      spot(x+68,y,96,"Open on PC",GREY,false,this::explore);
    }
    spot(left(),y,90,"Back",GREY,false,this::onClose);
  }
  private List<Row> build() throws Exception {
    var out=new ArrayList<Row>();
    if(tab==1){
      if(open!=null){
        Path f=root().resolve(open);var lines=Files.readAllLines(f);
        for(int i=0;i<lines.size();i++){int n=i;out.add(new Row(lines.get(i),"",()->{
          if(!canEdit()){note="Read only unless you are hosting as OP";return;}
          ask("line "+(n+1),lines.get(n),v->{try{lines.set(n,v);Files.write(f,lines);note="Saved. Restart to apply";}catch(Exception e){note=e.getMessage();}});
        }));}
      }else try(var list=Files.list(root().resolve(folder))){
        for(Path p:list.sorted().toList()){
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
      Path f=root().resolve("server.properties");var lines=Files.readAllLines(f);
      for(int i=0;i<lines.size();i++){
        int n=i,eq=lines.get(i).indexOf('=');if(eq<0||lines.get(i).startsWith("#"))continue;
        String k=lines.get(i).substring(0,eq),v=lines.get(i).substring(eq+1);
        Consumer<String> set=s->{if(!canEdit()){note="Only an OP who is hosting can save";return;}try{lines.set(n,k+"="+s);Files.write(f,lines);note="Saved. Restart to apply";}catch(Exception e){note=e.getMessage();}};
        out.add(new Row(k+": "+v,"",()->{if(v.equals("true")||v.equals("false")){set.accept(v.equals("true")?"false":"true");redo();}else ask(k,v,set);}));
      }
    }else if(tab==4){
      var g=gamerules();
      if(g==null){note="Join the server as an OP to see gamerules";return out;}
      var nodes=g.getChildren().stream().filter(n->!n.getName().startsWith("minecraft:")||g.getChild(n.getName().substring(10))==null).sorted(Comparator.comparing(n->n.getName())).toList();
      if(!asked&&Host.hosting){asked=true;for(var n:nodes)Host.command("gamerule "+n.getName());}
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
    if(!canEdit()){note="Only an OP who is hosting can delete";return;}
    if(!armed.equals(id))armed=id;else try{Files.delete(p);armed="";}catch(Exception e){note=e.getMessage();}
    redo();
  }
  private void perf(int ram,String mode){
    if(!canEdit()){note="Only an OP who is hosting can save";return;}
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
    if(!canEdit()){note="Only an OP who is hosting can install";return;}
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
    if(!canEdit()||(tab!=1&&tab!=2)){note="Open Files or Mods while hosting as OP";return;}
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
  @Override public void renderBackground(GuiGraphics g,int mx,int my,float a){
    super.renderBackground(g,mx,my,a);g.fill(left()-6,0,left()+wide()+6,height,0xFF14171F);
  }
  @Override public void render(GuiGraphics g,int mx,int my,float a){
    int x=left(),end=x+wide();
    super.render(g,mx,my,a);
    g.drawString(font,"Server dashboard",x,6,0xFFFFFFFF,true);
    g.drawString(font,Host.hosting?"\u25cf Running":"\u25cf Not hosting",x,17,Host.hosting?0xFF5BE584:0xFF9AA3B5,true);
    for(var s:spots){
      int c=s.b().isHovered()?0xFF4A5368:s.row()&&(s.y()-top())/22%2==1?0xFF1F232D:s.color();
      g.fill(s.x(),s.y(),s.x()+s.w(),s.y()+20,c);
      String name=s.t(),value="";int vc=0xFF9AA3B5,nc=0xFFFFFFFF;
      if(s.row()&&open==null){
        int cut=tab==1?name.lastIndexOf("  ("):tab>=3?name.indexOf(": "):-1;
        if(cut>0){value=name.substring(cut+2).trim();name=name.substring(0,cut);}
        if(tab==3||tab==4){name=name.replace('-',' ').replace('_',' ');name=Character.toUpperCase(name.charAt(0))+name.substring(1);}
        if(value.equals("true")){value="ON";vc=0xFF5BE584;}else if(value.equals("false")){value="OFF";vc=0xFFFF7B7B;}
        else if(tab>=3)vc=0xFF7FB0FF;
        if(name.endsWith("/"))nc=0xFFFFD666;
      }
      int vw=value.isEmpty()?0:Math.min(font.width(value),s.w()/2);
      g.drawString(font,font.plainSubstrByWidth(name,s.w()-vw-20),s.x()+7,s.y()+6,nc,true);
      if(vw>0)g.drawString(font,font.plainSubstrByWidth(value,vw),s.x()+s.w()-vw-7,s.y()+6,vc,true);
    }
    if(tab==0){
      var lines=Host.lines();int n=Math.max(1,(height-96)/11);
      off=Math.max(0,Math.min(off,lines.size()-n));
      int last=lines.size()-off,first=Math.max(0,last-n);
      g.fill(cx(),32,end,height-54,0xFF07090D);
      for(int i=first;i<last;i++){
        String l=lines.get(i);
        g.drawString(font,font.plainSubstrByWidth(l,cw()-10),cx()+5,36+(i-first)*11,l.contains("ERROR")?0xFFFF7B7B:l.contains("WARN")?0xFFFFD666:0xFFE6E9F0,false);
      }
    }
    String msg=apply!=null?"Editing "+editName:note;
    g.drawString(font,font.plainSubstrByWidth(msg,cw()-200),cx(),12,0xFFFFD666,true);
  }
  @Override public void onClose(){minecraft.setScreen(back);}
}
