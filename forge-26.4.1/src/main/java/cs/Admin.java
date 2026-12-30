package cs;
import com.google.gson.*;
import net.minecraft.client.Minecraft;
import java.io.*;
import java.net.http.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public class Admin {
  static Path file(String n){return Host.BASE.resolve("server").resolve(n);}
  // the server's creator is the only OP
  static void onlyCreator(JsonObject s) throws Exception {
    Path f=file("ops.json");
    if(!s.has("owner")&&Files.exists(f)){ // older servers: the creator was written first
      var l=JsonParser.parseString(Files.readString(f)).getAsJsonArray();
      if(!l.isEmpty()){s.add("owner",l.get(0).getAsJsonObject());Files.writeString(file("craftshare-server.json"),s.toString());}
    }
    if(!s.has("owner"))return;
    var who=s.getAsJsonObject("owner").deepCopy();who.addProperty("level",4);
    Files.writeString(f,"["+who+"]");
  }
  static boolean op(){
    try{
      if(Files.exists(Host.BASE.resolve("creator")))return true;
      Path f=file("ops.json");
      var l=Files.exists(f)?JsonParser.parseString(Files.readString(f)).getAsJsonArray():new JsonArray();
      if(l.isEmpty())return Host.hosting; // no ops yet: the host is in charge
      String id=Minecraft.getInstance().getUser().getProfileId().toString();
      for(var e:l)if(e.getAsJsonObject().get("uuid").getAsString().equals(id))return true;
    }catch(Exception e){e.printStackTrace();}
    return false;
  }
  static void power(String action){
    if(Host.hosting){Host.request=action;return;}
    new Thread(()->{try{
      if(Host.repo==null)throw new IOException("Join the server first");
      var body=new JsonObject();body.addProperty("message",action);
      body.addProperty("content",Base64.getEncoder().encodeToString(action.getBytes()));
      Host.text(Host.req(Host.API+Host.repo+Host.file("request")).PUT(HttpRequest.BodyPublishers.ofString(body.toString())).build());
      Host.add("Asked the host to "+action);
    }catch(Exception e){Host.add("Failed: "+e.getMessage());}}).start();
  }
  // host side: pick up a stop or restart asked for by another player
  static void poll(){
    try{
      var o=Host.json(Host.API+Host.repo+Host.file("request")).getAsJsonObject();
      String a=new String(Base64.getMimeDecoder().decode(o.get("content").getAsString()));
      var del=new JsonObject();del.addProperty("message","done");del.addProperty("sha",o.get("sha").getAsString());
      Host.text(Host.req(Host.API+Host.repo+Host.file("request")).method("DELETE",HttpRequest.BodyPublishers.ofString(del.toString())).build());
      Host.request=a;
    }catch(Exception none){}
  }
  static void addJar(Path jar){
    try{
      if(!Host.hosting||!op()||!jar.toString().endsWith(".jar")){Host.add("Only the creator, while hosting, can add .jar files");return;}
      String t=JsonParser.parseString(Files.readString(file("craftshare-server.json"))).getAsJsonObject().get("loader").getAsString();
      Path d=file(List.of("paper","purpur","spigot","bukkit").contains(t)?"plugins":"mods");
      Files.createDirectories(d);Files.copy(jar,d.resolve(jar.getFileName()),StandardCopyOption.REPLACE_EXISTING);
      Host.add("Added "+jar.getFileName()+". Press Restart to load it.");
    }catch(Exception e){Host.add("Failed: "+e.getMessage());}
  }
  static void wipe(String name){
    try{
      if(!Host.hosting||!op()){Host.add("Only the creator, while hosting, can delete player data");return;}
      var c=Minecraft.getInstance().getConnection();
      if(c!=null)for(var p:c.getOnlinePlayers())if(p.getProfile().name().equalsIgnoreCase(name)){Host.add("That player must be offline");return;}
      String id=null;
      for(var e:JsonParser.parseString(Files.readString(file("usercache.json"))).getAsJsonArray())
        if(e.getAsJsonObject().get("name").getAsString().equalsIgnoreCase(name))id=e.getAsJsonObject().get("uuid").getAsString();
      if(id==null){Host.add("Unknown player");return;}
      String u=id;int n=0;
      try(var w=Files.walk(Host.BASE.resolve("server"))){
        for(Path p:w.filter(x->x.getFileName().toString().matches(u+"\\.(dat|dat_old|json)")).toList()){Files.delete(p);n++;}
      }
      Host.add("Deleted "+n+" files for "+name);
    }catch(Exception e){Host.add("Failed: "+e.getMessage());}
  }
  static boolean exists() throws Exception {
    var r=Host.HTTP.send(Host.req(Host.API+Host.repo+"/releases/tags/"+Host.server).build(),HttpResponse.BodyHandlers.ofString());
    if(r.statusCode()==404)return false;
    if(r.statusCode()!=200)throw new IOException("GitHub HTTP "+r.statusCode());
    var rel=JsonParser.parseString(r.body()).getAsJsonObject();
    return !Host.assets(rel,"server").isEmpty()||!Host.assets(rel,"m-").isEmpty();
  }
  static void create(String loader,int ram,String name) throws Exception {create(loader,ram,name,false);}
  static void create(String loader,int ram,String name,boolean bedrock) throws Exception {
    if(bedrock&&!List.of("paper","purpur","spigot","bukkit").contains(loader))throw new IOException("Bedrock compatibility currently requires Paper or Purpur");
    Host.login();Host.repo="";
    if(!Host.select("state-"+System.currentTimeMillis()))throw new IOException("Stop your current server first");
    var body=new JsonObject();body.addProperty("tag_name",Host.server);body.addProperty("name",name);
    var r=Host.HTTP.send(Host.req(Host.API+Host.repo+"/releases").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(),HttpResponse.BodyHandlers.ofString());
    if(r.statusCode()>=300)throw new IOException(r.body());
    var u=Minecraft.getInstance().getUser();
    Files.createDirectories(Host.BASE);Path z=Host.BASE.resolve("new.zip");
    var settings=new JsonObject();settings.addProperty("loader",loader);settings.addProperty("ram",ram);settings.addProperty("version",Host.V);settings.addProperty("bedrock",bedrock);
    var owner=new JsonObject();owner.addProperty("uuid",u.getProfileId().toString());owner.addProperty("name",u.getName());settings.add("owner",owner);
    try(var out=new ZipOutputStream(Files.newOutputStream(z))){
      for(var f:Map.of("craftshare-server.json",settings.toString(),
          "eula.txt","eula=true\n","server.properties","motd=Our server\n",
          "ops.json","[{\"uuid\":\""+u.getProfileId()+"\",\"name\":\""+u.getName()+"\",\"level\":4}]").entrySet()){
        out.putNextEntry(new ZipEntry(f.getKey()));out.write(f.getValue().getBytes());
      }
    }
    Host.upload(Host.release().get("id").getAsString(),"server-"+System.currentTimeMillis()+".zip",z);
    Files.writeString(Host.BASE.resolve("creator"),"");
  }
  static void importPurpur(Path source,int ram,String name) throws Exception {importPurpur(source,ram,name,false);}
  static void importPurpur(Path source,int ram,String name,boolean bedrock) throws Exception {
    source=source.toAbsolutePath().normalize();
    if(!Files.isDirectory(source)||!Files.isRegularFile(source.resolve("server.jar"))||!Files.isRegularFile(source.resolve("world/level.dat")))
      throw new IOException("Choose the Purpur server folder with server.jar and world/level.dat");
    Host.progress("Scanning server",0);
    Path lockFile=source.resolve("world/session.lock");
    if(Files.exists(lockFile))try(FileChannel channel=FileChannel.open(lockFile,StandardOpenOption.READ,StandardOpenOption.WRITE)){
      FileLock lock;try{lock=channel.tryLock();}catch(OverlappingFileLockException e){lock=null;}
      if(lock==null)throw new IOException("Stop the Purpur server before importing its world");lock.release();
    }
    Host.login();Host.repo="";
    if(!Host.select("state-"+System.currentTimeMillis()))throw new IOException("Stop your current server first");
    Path root=source,dest=Host.BASE.resolve("server");Files.createDirectories(dest);Host.dir=dest;
    var u=Minecraft.getInstance().getUser();
    var settings=new JsonObject();settings.addProperty("loader","purpur");settings.addProperty("ram",ram);settings.addProperty("version",Host.V);settings.addProperty("bedrock",bedrock);
    var owner=new JsonObject();owner.addProperty("uuid",u.getProfileId().toString());owner.addProperty("name",u.getName());settings.add("owner",owner);
    List<Path> files;try(var walk=Files.walk(root)){files=walk.filter(Files::isRegularFile).sorted().toList();}
    files=files.stream().filter(p->{String n=root.relativize(p).toString().replace('\\','/');return !n.equals("craftshare-server.json")&&!n.equals("eula.txt")&&!n.startsWith("logs/")&&!n.startsWith("cache/")&&!n.startsWith("libraries/")&&!n.startsWith("versions/")&&!n.startsWith("plugins/.paper-remapped/")&&!n.equals("app-cds.jsa")&&!n.endsWith("session.lock")&&!n.equals("server.jar");}).toList();
    long total=0;for(Path p:files)total+=Files.size(p);long copied=0,lastUpdate=0;Host.progress("Copying server",0);
    for(Path p:files){
      String n=root.relativize(p).toString().replace('\\','/');Path to=dest.resolve(n).normalize();if(!to.startsWith(dest))throw new IOException("Unsafe server path: "+n);
      Files.createDirectories(to.getParent());
      try(var in=Files.newInputStream(p);var out=Files.newOutputStream(to)){
        byte[] buf=new byte[1024*1024];for(int len;(len=in.read(buf))>=0;){if(len==0)continue;out.write(buf,0,len);copied+=len;
          long now=System.nanoTime();if(now-lastUpdate>250_000_000L){Host.progress("Copying server",total==0?20:2+(int)(copied*18/total));lastUpdate=now;}}
      }
    }
    Files.writeString(dest.resolve("craftshare-server.json"),settings.toString());Files.writeString(dest.resolve("eula.txt"),"eula=true\n");
    var body=new JsonObject();body.addProperty("tag_name",Host.server);body.addProperty("name",name);
    var r=Host.HTTP.send(Host.req(Host.API+Host.repo+"/releases").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(),HttpResponse.BodyHandlers.ofString());
    if(r.statusCode()>=300)throw new IOException(r.body());
    for(int attempt=1;;attempt++)try{Host.save();break;}catch(IOException e){if(attempt>=3)throw e;Host.status("Upload interrupted; retrying ("+attempt+"/2)...");Thread.sleep(2000L*attempt);}
    Files.writeString(Host.BASE.resolve("creator"),"");
  }
  static JsonObject selectedSettings(String id) throws Exception {
    if(Host.busy)throw new IOException("Stop hosting before changing server options");
    Host.login();Host.repo="";if(!Host.select(id))throw new IOException("Stop hosting before changing server options");
    if(!exists())throw new IOException("This server has no uploaded files yet");
    Host.sync();return JsonParser.parseString(Files.readString(Host.dir.resolve("craftshare-server.json"))).getAsJsonObject();
  }
  static boolean bedrockEnabled(String id) throws Exception {
    JsonObject s=selectedSettings(id);return s.has("bedrock")&&s.get("bedrock").getAsBoolean();
  }
  static void setBedrock(String id,boolean enabled) throws Exception {
    Host.login();Host.repo="";
    JsonObject role=Host.json(Net.SERVICE+"/role?server="+java.net.URLEncoder.encode(id,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
    if(!role.get("role").getAsString().equals("owner"))throw new IOException("Only the server owner can change Bedrock compatibility");
    if(Host.hosting){applyBedrock(enabled);return;}
    if(Host.busy){power("bedrock:"+enabled);return;}
    if(!Host.select(id))throw new IOException("Stop your current server first");
    applyBedrock(enabled);
  }
  static void applyBedrock(boolean enabled) throws Exception {
    Path settingsFile=Host.dir.resolve("craftshare-server.json");
    JsonObject s=JsonParser.parseString(Files.readString(settingsFile)).getAsJsonObject();String loader=s.get("loader").getAsString();
    if(enabled&&!List.of("paper","purpur","spigot","bukkit").contains(loader))throw new IOException("Bedrock compatibility requires Paper or Purpur");
    if(s.has("bedrock")&&s.get("bedrock").getAsBoolean()==enabled)return;
    s.addProperty("bedrock",enabled);Files.writeString(settingsFile,s.toString());if(!Host.hosting)Host.save();
  }
  static void renameServer(String id,String name) throws Exception {
    if(name.isBlank()||name.length()>32)throw new IOException("Name must be 1 to 32 characters");
    Host.login();Host.repo="";if(!Host.select(id))throw new IOException("Stop your current server first");
    var rel=Host.release();var body=new JsonObject();body.addProperty("name",name.trim());
    Host.text(Host.req(Host.API+Host.repo+"/releases/"+rel.get("id").getAsString()).header("Content-Type","application/json")
      .method("PATCH",HttpRequest.BodyPublishers.ofString(body.toString())).build());
  }
  static void deleteServer(String id) throws Exception {
    Host.login();Host.repo="";if(!Host.select(id))throw new IOException("Stop your current server first");
    Host.text(Host.req(Host.API+Host.repo+"/servers").DELETE().build());
  }
}
