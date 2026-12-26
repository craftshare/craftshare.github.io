package cs;
import com.google.gson.*;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.net.URLEncoder;
import java.nio.file.*;
import java.util.*;

public class Dash extends Screen {
  private static final String[] TABS={"Console","Performance","Gamerules","Files","Mods","Properties"};
  private static final String[] HELP={"Server log, players and commands","Memory and Java settings. Saving needs a restart","Every gamerule. OPs, while connected",
    "Server files. Drag files here to add them","Search Modrinth and install. Restart afterwards","All of server.properties. Save, then Restart"};
  private final Map<String,String> values=new HashMap<>(), edits=new LinkedHashMap<>(); private boolean asked;
  private static final Map<String,String> PROPS=Map.ofEntries(Map.entry("motd","Text under the server name"),Map.entry("max-players","Most players at once"),
    Map.entry("difficulty","peaceful, easy, normal or hard"),Map.entry("gamemode","survival, creative, adventure or spectator"),Map.entry("pvp","Players can hurt each other"),
    Map.entry("view-distance","Chunks sent to players. Lower is faster"),Map.entry("simulation-distance","Chunks that stay active"),Map.entry("white-list","Only listed players can join"),
    Map.entry("online-mode","Checks accounts. Leave true, or anyone can impersonate you"),Map.entry("server-port","Port used on the host PC"),Map.entry("level-seed","Seed for new worlds only"),
    Map.entry("spawn-protection","Blocks around spawn that only OPs can change"),Map.entry("allow-flight","Do not kick players for flying"),Map.entry("hardcore","Death means spectator"));
  private final Screen back; private int tab, ram=4, mode, page; private boolean loaded; private String folder="", query="", armed="";
  private final List<StringWidget> rows=new ArrayList<>(); private StringWidget players; private EditBox input;
  private volatile List<String[]> found=List.of(); private volatile boolean dirty; private volatile String note="";
  private static final java.util.regex.Pattern RULE=java.util.regex.Pattern.compile("Gamerule (\\S+) is currently set to: (\\S+)");
  public Dash(Screen back){super(Component.literal("Server dashboard"));this.back=back;}
  private Button add(String t,String help,int x,int y,int w,Runnable r){return addRenderableWidget(Hub.tip(Ui.button(t,x,y,w,r),help));}
  private void text(String t,int x,int y,int w){addRenderableWidget(new StringWidget(x,y,w,10,Component.literal(t),font));}
  private static boolean canEdit(){return Host.hosting&&Admin.op();}
  private static Path root(){return Host.BASE.resolve("server");}
  private void command(String c){
    if(!Admin.op()){note="Only OPs can do that";return;}
    if(Host.hosting)Host.command(c);else if(minecraft.getConnection()!=null)minecraft.getConnection().sendCommand(c);else note="Join the server first";
  }
  // found by type, so it does not depend on the game's method names
  @SuppressWarnings("unchecked")
  private com.mojang.brigadier.tree.CommandNode<Object> gamerules(){
    var c=minecraft.getConnection();if(c==null)return null;
    try{
      for(var f:c.getClass().getDeclaredFields())if(f.getType()==com.mojang.brigadier.CommandDispatcher.class){
        f.setAccessible(true);
        return ((com.mojang.brigadier.CommandDispatcher<Object>)f.get(c)).getRoot().getChild("gamerule");
      }
    }catch(Exception e){e.printStackTrace();}
    return null;
  }
  @Override protected void init(){
    rows.clear();players=null;input=null;
    for(int i=0;i<TABS.length;i++){int n=i;add((i==tab?"> ":"")+TABS[i],HELP[i],6,28+i*22,80,()->{tab=n;note="";armed="";page=0;rebuildWidgets();});}
    add("Back","Close the dashboard",6,height-26,80,this::onClose);
    int x=94,w=width-x-8;
    text(HELP[tab],x,10,w);
    if(tab==0){
      players=addRenderableWidget(new StringWidget(x,24,w,10,Component.empty(),font));
      for(int y=38;y<height-64;y+=10)rows.add(addRenderableWidget(new StringWidget(x,y,w,10,Component.empty(),font)));
      add("Start","Join, and host if nobody is",x,height-50,60,()->{if(minecraft.getConnection()==null)Host.join(back,Host.DOMAIN,null);});
      add("Stop","Save and stop the server",x+64,height-50,60,()->Admin.power("stop"));
      add("Restart","Save and start again",x+128,height-50,60,()->Admin.power("restart"));
      input=addRenderableWidget(new EditBox(font,x,height-26,w-60,20,Component.literal("command")));input.setMaxLength(256);
      add("Send","Run the command (OP only)",x+w-55,height-26,55,()->{String c=input.getValue().replaceFirst("^/","");input.setValue("");if(!c.isBlank())command(c);});
    }else if(tab==1){
      if(!loaded)try{var o=Perf.read();ram=o.get("ram").getAsInt();if(o.has("flags"))mode=List.of(Perf.MODES).indexOf(o.get("flags").getAsString());loaded=true;}catch(Exception e){note="Join the server once first";}
      add("RAM: "+ram+" GB","Never more than half your PC: "+Perf.megabytes(ram)+" MB",x,30,200,()->{ram=ram%16+1;rebuildWidgets();});
      add("Java flags: "+Perf.MODES[mode],"aikar: smooth for most. zgc: short pauses, needs more RAM. default: plain Java",x,54,200,()->{mode=(mode+1)%3;rebuildWidgets();});
      add("Save","OP who is hosting only",x,78,200,()->{
        if(!canEdit())note="Only an OP who is hosting can save";
        else try{Perf.write(ram,Perf.MODES[mode],"");note="Saved. Press Restart to apply";}catch(Exception e){note=e.getMessage();}
      });
    }else if(tab==2){
      var g=gamerules();
      if(g==null)note="Join the server as an OP to see its gamerules";
      else{
        var nodes=g.getChildren().stream().filter(n->!n.getName().startsWith("minecraft:")||g.getChild(n.getName().substring(10))==null)
          .sorted(Comparator.comparing(n->n.getName())).toList();
        if(!asked&&Host.hosting){asked=true;for(var n:nodes)Host.command("gamerule "+n.getName());}
        int per=Math.max(1,(height-70)/21);if(page*per>=nodes.size())page=0;
        for(int i=page*per;i<Math.min(nodes.size(),(page+1)*per);i++){
          var n=nodes.get(i);String r=n.getName(),key=r.replace("minecraft:","");int y=26+(i-page*per)*21;
          boolean bool=n.getChildren().stream().anyMatch(a->a instanceof com.mojang.brigadier.tree.ArgumentCommandNode<?,?> arg&&arg.getType() instanceof com.mojang.brigadier.arguments.BoolArgumentType);
          if(bool){String v=values.getOrDefault(key,"?");
            add(key+": "+v,"gamerule "+r,x,y,w,()->{String next=v.equals("true")?"false":"true";values.put(key,next);command("gamerule "+r+" "+next);rebuildWidgets();});
          }else{
            text(key,x,y+5,w-124);
            var box=addRenderableWidget(new EditBox(font,x+w-120,y,70,20,Component.literal(key)));box.setValue(values.getOrDefault(key,""));
            add("Set","gamerule "+r,x+w-46,y,46,()->{String v=box.getValue().trim();if(!v.isEmpty()){values.put(key,v);command("gamerule "+r+" "+v);}});
          }
        }
        int total=nodes.size();
        add("Next page","Page "+(page+1)+" of "+((total+per-1)/per),x,height-36,80,()->{page=(page+1)*per<total?page+1:0;rebuildWidgets();});
      }
    }else if(tab==3){
      if(!canEdit()){note="Only an OP who is hosting can manage files";}
      else try(var list=Files.list(root().resolve(folder))){
        var all=list.sorted().toList();int per=Math.max(1,(height-90)/21);
        if(!folder.isEmpty())add("Up","Go to the folder above",x,24,40,()->{int c=folder.lastIndexOf('/');folder=c<0?"":folder.substring(0,c);page=0;rebuildWidgets();});
        text("/"+folder,x+46,30,w-46);
        for(int i=page*per;i<Math.min(all.size(),(page+1)*per);i++){
          Path p=all.get(i);String n=p.getFileName().toString();boolean dir=Files.isDirectory(p);int y=46+(i-page*per)*21;
          add(dir?n+"/":n,dir?"Open folder":"File",x,y,w-64,()->{if(dir){folder=folder.isEmpty()?n:folder+"/"+n;page=0;rebuildWidgets();}});
          if(!dir)add(armed.equals(n)?"Sure?":"Delete","Click twice to delete",x+w-60,y,60,()->{
            if(!armed.equals(n))armed=n;else try{Files.delete(p);armed="";}catch(Exception e){note=e.getMessage();}rebuildWidgets();});
        }
        add("Next page","More files",x,height-26,80,()->{page=(page+1)*per<all.size()?page+1:0;rebuildWidgets();});
      }catch(Exception e){note="No server files yet";}
    }else if(tab==5){
      if(!canEdit())note="Start the server first. Only an OP who is hosting can edit";
      else try{
        var lines=Files.readAllLines(root().resolve("server.properties")).stream().filter(l->!l.startsWith("#")&&l.contains("=")).sorted().toList();
        int per=Math.max(1,(height-70)/21);if(page*per>=lines.size())page=0;
        for(int i=page*per;i<Math.min(lines.size(),(page+1)*per);i++){
          String l=lines.get(i),k=l.substring(0,l.indexOf('=')),v=edits.getOrDefault(k,l.substring(l.indexOf('=')+1));int y=26+(i-page*per)*21;
          String help=PROPS.getOrDefault(k,k);
          if(v.equals("true")||v.equals("false"))add(k+": "+v,help,x,y,w,()->{edits.put(k,v.equals("true")?"false":"true");rebuildWidgets();});
          else{
            text(k,x,y+5,w/2);
            var box=addRenderableWidget(new EditBox(font,x+w/2,y,w-w/2,20,Component.literal(k)));box.setMaxLength(500);box.setValue(v);
            box.setResponder(t->{if(!t.equals(v))edits.put(k,t);});box.setTooltip(Tooltip.create(Component.literal(help)));
          }
        }
        int total=lines.size();
        add("Next page","Page "+(page+1)+" of "+((total+per-1)/per),x,height-36,80,()->{page=(page+1)*per<total?page+1:0;rebuildWidgets();});
        add("Save","Write changes. Restart to apply",x+84,height-36,80,()->save());
      }catch(Exception e){note="No server.properties yet";}
    }else{
      input=addRenderableWidget(new EditBox(font,x,24,w-64,20,Component.literal("search")));input.setValue(query);
      add("Search","Search Modrinth for 26.4.1",x+w-60,24,60,()->{query=input.getValue();search();});
      var f=found;
      for(int i=0;i<f.size()&&48+i*21<height-40;i++){var m=f.get(i);add("Install "+m[1],m[2],x,48+i*21,w,()->install(m[0],m[1]));}
    }
    var status=addRenderableWidget(new StringWidget(94,height-(tab==0?62:12),width-100,10,Component.literal(note),font));noteLine=status;
  }
  private StringWidget noteLine;
  private void save(){
    if(!canEdit()){note="Only an OP who is hosting can save";return;}
    try{
      Path f=root().resolve("server.properties");var out=new ArrayList<String>();
      for(String l:Files.readAllLines(f)){int eq=l.indexOf('=');String k=eq<0?"":l.substring(0,eq);out.add(edits.containsKey(k)?k+"="+edits.get(k):l);}
      Files.write(f,out);edits.clear();note="Saved. Press Restart to apply";
    }catch(Exception e){note="Save failed: "+e.getMessage();}
  }
  private static String loader() throws Exception {return Perf.read().get("loader").getAsString();}
  private static boolean plugins(String l){return List.of("paper","purpur","spigot","bukkit").contains(l);}
  private static String enc(String s){return URLEncoder.encode(s,java.nio.charset.StandardCharsets.UTF_8);}
  private void search(){
    note="Searching...";
    new Thread(()->{try{
      String l=loader();
      var hits=Host.json("https://api.modrinth.com/v2/search?limit=8&query="+enc(query)+"&facets="+enc("[[\"versions:"+Host.V+"\"],[\"categories:"+l+"\"],[\"server_side!=unsupported\"]]")).getAsJsonObject().getAsJsonArray("hits");
      var out=new ArrayList<String[]>();
      for(var h:hits){var o=h.getAsJsonObject();out.add(new String[]{o.get("project_id").getAsString(),o.get("title").getAsString(),o.get("description").getAsString()});}
      found=out;note=out.isEmpty()?"Nothing found for this server type":"";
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
    }catch(Exception e){note="Install failed: "+e.getMessage();}}).start();
  }
  @Override public void onFilesDrop(List<Path> files){
    if(!canEdit()||(tab!=3&&tab!=4)){note="Open Files or Mods while hosting as OP";return;}
    for(Path p:files)try{
      if(tab==4)Admin.addJar(p);else Files.copy(p,root().resolve(folder).resolve(p.getFileName()),StandardCopyOption.REPLACE_EXISTING);
      note="Added "+p.getFileName();
    }catch(Exception e){note=e.getMessage();}
    rebuildWidgets();
  }
  @Override public void tick(){
    if(dirty){dirty=false;rebuildWidgets();}
    noteLine.setMessage(Component.literal(note));
    if(tab==2){
      boolean changed=false;
      for(String l:Host.lines()){var m=RULE.matcher(l);if(m.find()){String k=m.group(1).replace("minecraft:","");if(!values.containsKey(k)){values.put(k,m.group(2));changed=true;}}}
      if(changed)rebuildWidgets();
    }
    if(tab!=0)return;
    var c=minecraft.getConnection();
    players.setMessage(Component.literal("Players: "+(c==null?"not connected":String.join(", ",c.getOnlinePlayers().stream().map(p->p.getProfile().name()).toList()))));
    var lines=Host.lines();
    for(int i=0;i<rows.size();i++){int j=lines.size()-rows.size()+i;rows.get(i).setMessage(Component.literal(j<0?"":font.plainSubstrByWidth(lines.get(j),width-102)));}
  }
  @Override public void onClose(){minecraft.gui.setScreen(back);}
}
