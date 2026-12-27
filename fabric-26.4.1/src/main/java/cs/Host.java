package cs;
import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public class Host {
  public static volatile boolean bypass, busy;
  static final String V="26.4.1";
  static volatile String API=Net.SERVICE+"/gh";
  static final HttpClient HTTP=HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(15)).build();
  static final HttpClient FOLLOW=HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();
  static String repo, sha; static ServerData entry;
  static Process proc; static Path dir; static volatile boolean ready;

  static final String DOMAIN=Settings.DOMAIN, CLIENT_ID=Settings.CLIENT_ID;
  static volatile boolean quitting;
  static volatile String last="Connecting...";
  private static final ArrayDeque<String> LOG=new ArrayDeque<>();
  static synchronized void add(String x){LOG.add(x);if(LOG.size()>200)LOG.remove();}
  static synchronized List<String> lines(){return new ArrayList<>(LOG);}
  static void command(String c){
    if(proc==null||!proc.isAlive()){add("Only the current host can use the console.");return;}
    try{var o=proc.getOutputStream();o.write((c+"\n").getBytes());o.flush();add("> "+c);}catch(IOException e){add(e.getMessage());}
  }
  public static boolean holdQuit(){
    if(!hosting||quitting)return false; // a second Quit click after an error exits
    quitting=true;Ui.open(new Ui.Status(null));status("Saving and stopping the server...");
    new Thread(()->{try{stop();}catch(Exception e){e.printStackTrace();}}).start();
    return true;
  }
  static volatile String request;
  static volatile boolean stopped, expired;
  static Thread log; static Screen home; static List<String> cmd2;
  static void launch() throws Exception {
    ready=false;Extras.reset();
    var run=new ArrayList<String>();run.add(cmd2.get(0));run.addAll(Perf.flags());run.addAll(cmd2.subList(2,cmd2.size()));
    proc=new ProcessBuilder(run).directory(dir.toFile()).redirectErrorStream(true).start();
    var out=proc.inputReader();
    log=new Thread(()->out.lines().forEach(x->{add(x);Extras.line(x);System.out.println("[server] "+x);if(x.contains("Done ("))ready=true;}));
    log.start();
    while(!ready&&proc.isAlive())Thread.sleep(500);
    if(!ready)throw new IOException("Server failed to start; open the console");
  }
  static void whitelist() throws Exception {
    var u=Minecraft.getInstance().getUser();String id=u.getProfileId().toString();
    Path f=dir.resolve("whitelist.json");
    var list=Files.exists(f)?JsonParser.parseString(Files.readString(f)).getAsJsonArray():new JsonArray();
    for(var e:list)if(e.getAsJsonObject().get("uuid").getAsString().equals(id))return;
    var me=new JsonObject();me.addProperty("uuid",id);me.addProperty("name",u.getName());list.add(me);
    Files.writeString(f,list.toString());
  }
  static final Path TOKEN=Path.of("config/craftshare-token.txt"), ROOT=Path.of("craftshare").toAbsolutePath();
  static volatile Path BASE=ROOT;
  static volatile String server="state";
  static boolean select(String id){
    if(busy&&!id.equals(server))return false;
    server=id;BASE=id.equals("state")?ROOT:ROOT.resolve(id);BASE=ROOT.resolve("group-"+Integer.toHexString(Net.SERVICE.hashCode())).resolve(id);return true;
  }
  static String file(String kind){return "/contents/"+kind+(server.equals("state")?"":"-"+server)+".json";}
  static String token, address="";
  static volatile boolean closing, hosting, hooked;
  public static boolean trusted(String host){return DOMAIN.equalsIgnoreCase(host);}
  static volatile boolean background; // started from the dashboard, without joining
  static final Path KEEP=Path.of("config/craftshare-keep-running");
  static boolean keep(){return Files.exists(KEEP);}
  static void toggleKeep(){
    try{if(keep())Files.delete(KEEP);else{Files.createDirectories(KEEP.getParent());Files.createFile(KEEP);}}catch(IOException e){add(e.getMessage());}
  }
  static synchronized void startBackground(Screen parent){
    if(busy)return;
    background=true;join(parent,DOMAIN,null);
  }
  public static synchronized void join(Screen parent,String domain,ServerData data){
    if(busy){
      if(hosting&&ready)try{connect(parent,Files.readString(BASE.resolve("local")));}catch(IOException e){status("Error: "+e.getMessage());}
      return;
    }
    busy=true; home=parent; entry=data; quitting=false; last="Connecting..."; if(!background)Ui.open(new Ui.Status(parent));
    Thread t=new Thread(()->{try{run(parent);}catch(Exception e){e.printStackTrace();status("Error: "+e.getMessage());Ui.open(new Ui.Status(parent));}finally{if(proc!=null)proc.destroy();hosting=false;busy=false;background=false;if(quitting&&!last.startsWith("Error"))Minecraft.getInstance().execute(Minecraft.getInstance()::stop);}},"craftshare");
    t.setDaemon(true);t.start();
    if(!hooked){hooked=true;Runtime.getRuntime().addShutdownHook(new Thread(()->{try{if(hosting){stop();Thread w=worker;if(w!=null)w.join();}}catch(Exception e){e.printStackTrace();}}));}
    worker=t;
  }
  static volatile Thread worker;
  static void login() throws Exception {if(token==null)token=Net.login();}
  static void status(String s){last=s;add("[CraftShare] "+s);System.out.println("[CraftShare] "+s);if(entry!=null)Minecraft.getInstance().execute(()->entry.motd=Component.literal(s));}
  static void connect(Screen parent,String addr){
    Minecraft mc=Minecraft.getInstance();
    mc.execute(()->{bypass=true;ConnectScreen.startConnecting(parent,mc,ServerAddress.parseString(addr),new ServerData("CraftShare",addr,ServerData.Type.OTHER),false,null);bypass=false;});
  }
  static HttpRequest.Builder req(String url){
    var b=HttpRequest.newBuilder(URI.create(url)).header("User-Agent","CraftShare/0.1 (github.com)").timeout(java.time.Duration.ofMinutes(10));
    if(url.startsWith(Net.SERVICE))b.header("Authorization","Bearer "+token).header("X-Server",server);
    return b;
  }
  static <T> HttpResponse<T> send(HttpRequest r,HttpResponse.BodyHandler<T> h) throws Exception {
    for(int i=1;;i++){
      try{var res=FOLLOW.send(r,h);if(res.statusCode()==401)token=null;if(res.statusCode()<500||i>=4)return res;}
      catch(IOException e){if(i>=4)throw e;}
      Thread.sleep(2000L*i);
    }
  }
  static String text(HttpRequest r) throws Exception {
    var res=send(r,BodyHandlers.ofString());
    if(res.statusCode()>=300)throw new IOException("HTTP "+res.statusCode()+" "+r.uri());
    return res.body();
  }
  static String get(String u) throws Exception {return text(req(u).build());}
  static JsonElement json(String u) throws Exception {return JsonParser.parseString(get(u));}
  static void download(String u,Path to) throws Exception {
    Files.deleteIfExists(to);
    var res=send(req(u).build(),BodyHandlers.ofFile(to));
    if(res.statusCode()>=300)throw new IOException("Download failed "+u);
  }
  static synchronized boolean writeLock() throws Exception {
    var lock=new JsonObject();lock.addProperty("address",address);lock.addProperty("closing",closing);lock.addProperty("time",expired?0:System.currentTimeMillis()/1000);lock.addProperty("stopped",stopped);
    var body=new JsonObject();body.addProperty("message","lock");
    body.addProperty("content",Base64.getEncoder().encodeToString(lock.toString().getBytes()));
    if(sha!=null)body.addProperty("sha",sha);
    var res=HTTP.send(req(API+repo+file("lock")).PUT(HttpRequest.BodyPublishers.ofString(body.toString())).build(),BodyHandlers.ofString());
    if(res.statusCode()>=300)return false;
    sha=JsonParser.parseString(res.body()).getAsJsonObject().getAsJsonObject("content").get("sha").getAsString();
    return true;
  }
  static JsonObject readLock() throws Exception {
    var r=HTTP.send(req(API+repo+file("lock")).build(),BodyHandlers.ofString());
    if(r.statusCode()==404){sha=null;return null;}
    if(r.statusCode()==401){token=null;throw new IOException("Sign-in expired, join again");}
    if(r.statusCode()!=200)throw new IOException("GitHub HTTP "+r.statusCode());
    var o=JsonParser.parseString(r.body()).getAsJsonObject();sha=o.get("sha").getAsString();
    return JsonParser.parseString(new String(Base64.getMimeDecoder().decode(o.get("content").getAsString()))).getAsJsonObject();
  }
  static void run(Screen parent) throws Exception {
    login();
    repo="";
    if(!Admin.exists()){Ui.open(new Ui.Create(parent));return;}
    while(true){
      proc=null;ready=false;closing=false;stopped=false;expired=false;address="";
      var l=readLock();
      if(l!=null&&System.currentTimeMillis()/1000-l.get("time").getAsLong()<180){
        String a=l.get("address").getAsString();
        if(a.isEmpty()||l.get("closing").getAsBoolean()){status("Waiting for the host...");Thread.sleep(5000);continue;}
        if(background){status("Someone else is already hosting");return;}
        address=a;
        connect(parent,a);
        new Thread(()->{try{sync();}catch(Exception e){e.printStackTrace();}}).start();
        watch();
        Thread.sleep(3000);
        var after=readLock();
        if(after==null||(after.get("closing").getAsBoolean()&&!(after.has("stopped")&&after.get("stopped").getAsBoolean())))continue; // host left: take over
        return;
      }
      if(!writeLock()){Thread.sleep(5000);continue;}
      hosting=true;
      Thread beat=new Thread(()->{while(true){try{Thread.sleep(45000);if(!writeLock()){var cur=readLock();if(cur==null||cur.get("address").getAsString().equals(address)){if(!writeLock())status("Lost lock");}else status("Lost lock");}}catch(InterruptedException e){return;}catch(Exception e){e.printStackTrace();}}});
      beat.setDaemon(true);beat.start();
      try{host(parent);}catch(Exception e){
        {beat.interrupt();beat.join();var del=new JsonObject();del.addProperty("message","unlock");del.addProperty("sha",sha);
          try{text(req(API+repo+file("lock")).method("DELETE",HttpRequest.BodyPublishers.ofString(del.toString())).build());}catch(Exception x){e.addSuppressed(x);}}
        throw e;}finally{beat.interrupt();beat.join();}
      return;
    }
  }
  // returns once we have been in a world and then left, or never got in within 2 minutes
  static void watch() throws Exception {
    boolean joined=false;int gone=0,waited=0,tick=0;
    while(!quitting&&((proc!=null&&(background||keep()))||gone<5&&(joined||waited++<120))&&(proc==null||proc.isAlive())){
      Thread.sleep(1000);
      if(Minecraft.getInstance().getConnection()!=null){joined=true;gone=0;}else if(joined)gone++;
      if(proc==null)continue;
      if(Extras.idle()){status("Nobody online, stopping");stopped=true;return;}
      if(++tick%10==0&&request==null)Admin.poll();
      String r=request;request=null;
      if("stop".equals(r)){stopped=true;return;}
      if("restart".equals(r)){
        status("Restarting...");boolean was=joined&&gone==0;stop();proc.waitFor();log.join();
        String addr=Files.readString(BASE.resolve("local"));
        launch();closing=false;writeLock();if(was)connect(home,addr);joined=false;gone=0;waited=0;
      }
    }
  }
  static JsonObject release() throws Exception {return json(API+repo+"/releases/tags/"+server).getAsJsonObject();}
  static List<JsonObject> assets(JsonObject rel,String prefix){
    var l=new ArrayList<JsonObject>();
    for(var a:rel.getAsJsonArray("assets"))if((!a.getAsJsonObject().has("state")||a.getAsJsonObject().get("state").getAsString().equals("uploaded"))&&a.getAsJsonObject().get("name").getAsString().startsWith(prefix))l.add(a.getAsJsonObject());
    l.sort(Comparator.comparing((JsonObject a)->a.get("created_at").getAsString()).reversed());
    return l;
  }
  static void fetch(JsonObject asset,Path to) throws Exception {
    Files.deleteIfExists(to);
    var r=HTTP.send(req(asset.get("url").getAsString()).header("Accept","application/octet-stream").build(),BodyHandlers.ofFile(to));
    if(r.statusCode()==302)download(r.headers().firstValue("location").orElseThrow(),to);
    else if(r.statusCode()!=200)throw new IOException("Asset HTTP "+r.statusCode());
  }
  static final int N=64;
  static List<List<Path>> buckets() throws IOException {return buckets(N);}
  static List<List<Path>> buckets(int count) throws IOException {
    var out=new ArrayList<List<Path>>();for(int i=0;i<count;i++)out.add(new ArrayList<>());
    // Paper and Purpur rebuild these folders from the server jar, so never transfer them
    Path cfg=dir.resolve("craftshare-server.json");
    boolean paper=Files.exists(cfg)&&Files.readString(cfg).matches("(?s).*\"loader\"\\s*:\\s*\"(paper|purpur)\".*");
    try(var w=Files.walk(dir)){
      w.filter(Files::isRegularFile).sorted(Comparator.comparing(Host::name)).forEach(p->{
        String n=name(p);if(!n.startsWith("logs/")&&!n.endsWith("session.lock")&&!(paper&&n.matches("(cache|libraries|versions|plugins/\\.paper-remapped)/.*")))out.get(Math.floorMod(n.hashCode(),count)).add(p);});
    }
    return out;
  }
  static String name(Path p){return dir.relativize(p).toString().replace('\\','/');}
  static String hash(List<Path> files) throws Exception {
    var d=java.security.MessageDigest.getInstance("SHA-256");
    for(Path p:files){d.update((name(p)+"\0"+Files.size(p)+"\0").getBytes());
      try(var in=Files.newInputStream(p)){var b=new byte[65536];for(int n;(n=in.read(b))>0;)d.update(b,0,n);}}
    return HexFormat.of().formatHex(d.digest());
  }
  // make the local copy match the latest save, downloading only what changed
  static synchronized void sync() throws Exception {
    dir=BASE.resolve("server");
    if(Files.exists(BASE.resolve("dirty"))){ // last upload failed: keep that copy
      if(Files.exists(dir))Files.move(dir,BASE.resolve("backup-"+System.currentTimeMillis()));
      Files.delete(BASE.resolve("dirty"));
    }
    Files.createDirectories(dir);
    var rel=release();var zips=assets(rel,"server");var mans=assets(rel,"m-");
    Path tmp=BASE.resolve("down.tmp"), seen=BASE.resolve("imported");
    String made=zips.isEmpty()?"":zips.get(0).get("created_at").getAsString();
    if(!zips.isEmpty()&&(mans.isEmpty()||made.compareTo(mans.get(0).get("created_at").getAsString())>0)){
      if(Files.exists(seen)&&Files.readString(seen).equals(made)&&Files.exists(dir.resolve("craftshare-server.json")))return;
      for(var b:buckets())for(Path p:b)Files.delete(p);
      fetch(zips.get(0),tmp);unzip(tmp);Files.writeString(seen,made);return;
    }
    if(mans.isEmpty())throw new IOException("Upload server.zip to the 'state' release first");
    fetch(mans.get(0),tmp);
    var want=JsonParser.parseString(Files.readString(tmp)).getAsJsonArray();
    int count=want.size();if(count<1||count>256)throw new IOException("Unsupported server save format");
    var have=buckets(count);
    for(int i=0;i<count;i++){
      String h=want.get(i).getAsString();
      if(hash(have.get(i)).equals(h))continue;
      for(Path p:have.get(i))Files.delete(p);
      var a=assets(rel,"b-"+h);
      if(a.isEmpty()){if(!hash(List.of()).equals(h))throw new IOException("Save is incomplete");continue;}
      fetch(a.get(0),tmp);unzip(tmp);
    }
  }
  static void upload(String id,String name,Path file) throws Exception {
    text(req(Net.SERVICE+"/gh-upload"+"/releases/"+id+"/assets?name="+name)
      .header("Content-Type","application/octet-stream").POST(HttpRequest.BodyPublishers.ofFile(file)).build());
  }
  static synchronized void save() throws Exception {
    var rel=release();String id=rel.get("id").getAsString();
    var keep=new HashSet<String>();var man=new JsonArray();
    var old=assets(rel,"m-");
    Path tmp=BASE.resolve("up.tmp");
    if(!old.isEmpty()){keep.add(old.get(0).get("name").getAsString());fetch(old.get(0),tmp);
      for(var h:JsonParser.parseString(Files.readString(tmp)).getAsJsonArray())keep.add("b-"+h.getAsString()+".zip");}
    for(var files:buckets()){
      String h=hash(files), n="b-"+h+".zip";man.add(h);keep.add(n);
      if(files.isEmpty()||!assets(rel,n).isEmpty())continue;
      try(var out=new ZipOutputStream(Files.newOutputStream(tmp))){
        for(Path p:files){out.putNextEntry(new ZipEntry(name(p)));Files.copy(p,out);}
      }
      for(var a:release().getAsJsonArray("assets")){var o=a.getAsJsonObject();
        if(o.get("name").getAsString().equals(n))text(req(API+repo+"/releases/assets/"+o.get("id").getAsString()).DELETE().build());}
      upload(id,n,tmp);
    }
    String m="m-"+System.currentTimeMillis()+".json";keep.add(m);
    Files.writeString(tmp,man.toString());upload(id,m,tmp);
    for(var a:assets(release(),""))if(!keep.contains(a.get("name").getAsString()))text(req(API+repo+"/releases/assets/"+a.get("id").getAsString()).DELETE().build());
  }
  // relay.jar ships inside the mod: it shares the local port through e4mc, so it works with Purpur too
  static Process tunnel(String port) throws Exception {
    Path jar=BASE.resolve("relay.jar");
    try(var in=Host.class.getResourceAsStream("/craftshare-relay.bin")){
      if(in==null)throw new IOException("This build has no relay inside");
      Files.copy(in,jar,StandardCopyOption.REPLACE_EXISTING);
    }
    var p=new ProcessBuilder(java(),"-Xmx128m","-jar",jar.toString(),port).redirectErrorStream(true).start();
    var out=p.inputReader();var found=new java.util.concurrent.CompletableFuture<String>();
    Thread r=new Thread(()->out.lines().forEach(x->{add("[relay] "+x);System.out.println("[relay] "+x);if(x.startsWith("Domain assigned: "))found.complete(x.substring(17).trim());}));
    r.setDaemon(true);r.start();
    try{address=found.get(30,java.util.concurrent.TimeUnit.SECONDS);}catch(Exception e){p.destroy();throw new IOException("Relay failed; open the console");}
    return p;
  }
  static void host(Screen parent) throws Exception {
    status("Downloading changes...");
    sync();
    var s=JsonParser.parseString(Files.readString(dir.resolve("craftshare-server.json"))).getAsJsonObject();
    String loader=s.get("loader").getAsString();
    String made=s.has("version")?s.get("version").getAsString():"26.4.1";
    if(!made.equals(V))throw new IOException("This server needs Minecraft "+made);
    if(!Files.exists(dir.resolve(".installed"))){status("Installing "+loader+"...");install(loader);Files.createFile(dir.resolve(".installed"));}
    status("Starting server...");
    Admin.onlyCreator(s);
    Extras.beforeStart(dir);
    whitelist();
    var cmd=new ArrayList<String>(List.of(java(),"-Xmx"+s.get("ram").getAsInt()+"G"));
    if(loader.endsWith("forge")){
      String os=System.getProperty("os.name").startsWith("Windows")?"win_args.txt":"unix_args.txt";
      try(var w=Files.walk(dir.resolve("libraries"))){
        var args=w.filter(p->p.endsWith(os)).findFirst();
        if(args.isPresent())cmd.add("@"+args.get());
        else try(var l=Files.list(dir)){cmd.add("-jar");cmd.add(l.map(p->p.getFileName().toString()).filter(n->n.endsWith("-shim.jar")).findFirst().orElseThrow());}
      }
    }else{cmd.add("-jar");cmd.add(loader.equals("quilt")?"quilt-server-launch.jar":"cs-server.jar");}
    cmd.add("nogui");
    cmd2=cmd;request=null;
    launch();
    Files.writeString(BASE.resolve("dirty"),"");
    String port="25565";
    for(var x:Files.readAllLines(dir.resolve("server.properties")))if(x.startsWith("server-port="))port=x.substring(12).trim();
    Process bore=tunnel(port);
    try{
      writeLock();
      Files.writeString(BASE.resolve("local"),"localhost:"+port);
      if(!quitting)try{if(background)status("Server running. Join it from the CraftShare list");else connect(parent,"localhost:"+port);watch();}catch(Exception e){e.printStackTrace();status("Problem while hosting, saving: "+e.getMessage());}
      status("Saving world, please wait...");if(!quitting&&!background)Ui.open(new Ui.Status(parent));
      stop();proc.waitFor();log.join();
    }finally{bore.destroy();}
    status("Saving...");
    Files.writeString(BASE.resolve("dirty"),"");
    for(int i=1;;i++){try{save();break;}catch(IOException e){if(i>=3)throw e;status("Save failed, retrying...");Thread.sleep(5000L*i);}}
    Files.delete(BASE.resolve("dirty"));
    if(stopped){expired=true;writeLock();status("Server stopped and saved.");return;}
    var del=new JsonObject();del.addProperty("message","unlock");del.addProperty("sha",sha);
    synchronized(Host.class){del.addProperty("sha",sha);}
    text(req(API+repo+file("lock")).method("DELETE",HttpRequest.BodyPublishers.ofString(del.toString())).build());
    status("Saved.");
  }
  static synchronized void stop() throws IOException {
    if(proc!=null&&proc.isAlive()){closing=true;try{writeLock();}catch(Exception e){e.printStackTrace();}var o=proc.getOutputStream();o.write("stop\n".getBytes());o.flush();}
  }
  static String java(){return Path.of(System.getProperty("java.home"),"bin","java").toString();}
  static void exec(Path in,String... c) throws Exception {
    if(new ProcessBuilder(c).directory(in.toFile()).inheritIO().start().waitFor()!=0)throw new IOException("Installer failed");
  }
  static void install(String l) throws Exception {
    Path jar=dir.resolve("cs-server.jar");
    switch(l){
      case "paper"->download(json("https://fill.papermc.io/v3/projects/paper/versions/"+V+"/builds/latest").getAsJsonObject().getAsJsonObject("downloads").getAsJsonObject("server:default").get("url").getAsString(),jar);
      case "purpur"->download("https://api.purpurmc.org/v2/purpur/"+V+"/latest/download",jar);
      case "fabric"->{
        String m="https://meta.fabricmc.net/v2/versions/";
        String a=json(m+"loader").getAsJsonArray().get(0).getAsJsonObject().get("version").getAsString();
        String b=json(m+"installer").getAsJsonArray().get(0).getAsJsonObject().get("version").getAsString();
        download(m+"loader/"+V+"/"+a+"/"+b+"/server/jar",jar);
      }
      case "quilt"->{
        download("https://quiltmc.org/api/v1/download-latest-installer/java-universal",dir.resolve("q.jar"));
        exec(dir,java(),"-jar","q.jar","install","server",V,"--download-server","--install-dir=.");
      }
      case "spigot","bukkit"->{
        Path b=dir.resolveSibling("buildtools");Files.createDirectories(b);
        download("https://hub.spigotmc.org/jenkins/job/BuildTools/lastSuccessfulBuild/artifact/target/BuildTools.jar",b.resolve("BuildTools.jar"));
        var c=new ArrayList<>(List.of(java(),"-jar","BuildTools.jar","--rev",V));
        if(l.equals("bukkit"))c.addAll(List.of("--compile","craftbukkit"));
        exec(b,c.toArray(String[]::new));
        Files.copy(b.resolve((l.equals("bukkit")?"craftbukkit-":"spigot-")+V+".jar"),jar,StandardCopyOption.REPLACE_EXISTING);
      }
      case "neoforge","forge"->{
        boolean neo=l.equals("neoforge");
        String root=neo?"https://maven.neoforged.net/releases/net/neoforged/neoforge/":"https://maven.minecraftforge.net/net/minecraftforge/forge/";
        String ver=null;
        for(var part:get(root+"maven-metadata.xml").split("<version>")){
          String x=part.split("<")[0];
          if(x.startsWith(V+(neo?".":"-"))){ver=x;if(!neo)break;} // Forge lists newest first
        }
        if(ver==null)throw new IOException("No "+l+" build for "+V+" yet");
        download(root+ver+"/"+l+"-"+ver+"-installer.jar",dir.resolve("i.jar"));
        exec(dir,java(),"-jar","i.jar","--installServer");
      }
      default->throw new IOException("Unknown type "+l);
    }
  }
  static void unzip(Path z) throws IOException {
    try(var in=new ZipInputStream(Files.newInputStream(z))){
      for(ZipEntry e;(e=in.getNextEntry())!=null;){
        Path p=dir.resolve(e.getName()).normalize();
        if(!p.startsWith(dir))throw new IOException("Unsafe zip");
        if(e.isDirectory())continue;
        Files.createDirectories(p.getParent());Files.copy(in,p,StandardCopyOption.REPLACE_EXISTING);
      }
    }
  }
}
