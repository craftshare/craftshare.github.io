package cs;
import com.google.gson.*;
import net.minecraft.client.Minecraft;
import java.io.*;
import java.net.http.*;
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
  static void create(String loader,int ram,String name) throws Exception {
    Host.login();Host.repo="";
    if(!Host.select("state-"+System.currentTimeMillis()))throw new IOException("Stop your current server first");
    var body=new JsonObject();body.addProperty("tag_name",Host.server);body.addProperty("name",name);
    var r=Host.HTTP.send(Host.req(Host.API+Host.repo+"/releases").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(),HttpResponse.BodyHandlers.ofString());
    if(r.statusCode()>=300)throw new IOException(r.body());
    var u=Minecraft.getInstance().getUser();
    Files.createDirectories(Host.BASE);Path z=Host.BASE.resolve("new.zip");
    try(var out=new ZipOutputStream(Files.newOutputStream(z))){
      for(var f:Map.of("craftshare-server.json","{\"loader\":\""+loader+"\",\"ram\":"+ram+",\"version\":\""+Host.V+"\",\"owner\":{\"uuid\":\""+u.getProfileId()+"\",\"name\":\""+u.getName()+"\"}}",
          "eula.txt","eula=true\n","server.properties","motd=Our server\n",
          "ops.json","[{\"uuid\":\""+u.getProfileId()+"\",\"name\":\""+u.getName()+"\",\"level\":4}]").entrySet()){
        out.putNextEntry(new ZipEntry(f.getKey()));out.write(f.getValue().getBytes());
      }
    }
    Host.upload(Host.release().get("id").getAsString(),"server-"+System.currentTimeMillis()+".zip",z);
    Files.writeString(Host.BASE.resolve("creator"),"");
  }
  static void importPurpur(Path source,int ram,String name) throws Exception {
    source=source.toAbsolutePath().normalize();
    if(!Files.isDirectory(source)||!Files.isRegularFile(source.resolve("server.jar"))||!Files.isRegularFile(source.resolve("world/level.dat")))
      throw new IOException("Choose the Purpur server folder with server.jar and world/level.dat");
    Host.login();Host.repo="";
    if(!Host.select("state-"+System.currentTimeMillis()))throw new IOException("Stop your current server first");
    Path root=source,dest=Host.BASE.resolve("server");Files.createDirectories(dest);Host.dir=dest;
    var u=Minecraft.getInstance().getUser();
    var settings=new JsonObject();settings.addProperty("loader","purpur");settings.addProperty("ram",ram);settings.addProperty("version",Host.V);
    var owner=new JsonObject();owner.addProperty("uuid",u.getProfileId().toString());owner.addProperty("name",u.getName());settings.add("owner",owner);
    try(var walk=Files.walk(root)){
      for(Path p:walk.filter(Files::isRegularFile).sorted().toList()){
        String n=root.relativize(p).toString().replace('\\','/');
        if(n.equals("craftshare-server.json")||n.equals("eula.txt"))continue;
        if(n.startsWith("logs/")||n.startsWith("cache/")||n.startsWith("libraries/")||n.startsWith("versions/")||n.startsWith("plugins/.paper-remapped/")||n.equals("app-cds.jsa")||n.endsWith("session.lock")||n.equals("server.jar"))continue;
        Path to=dest.resolve(n).normalize();if(!to.startsWith(dest))throw new IOException("Unsafe server path: "+n);
        Files.createDirectories(to.getParent());Files.copy(p,to,StandardCopyOption.REPLACE_EXISTING);
      }
    }
    Files.writeString(dest.resolve("craftshare-server.json"),settings.toString());Files.writeString(dest.resolve("eula.txt"),"eula=true\n");
    var body=new JsonObject();body.addProperty("tag_name",Host.server);body.addProperty("name",name);
    var r=Host.HTTP.send(Host.req(Host.API+Host.repo+"/releases").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(),HttpResponse.BodyHandlers.ofString());
    if(r.statusCode()>=300)throw new IOException(r.body());
    Host.status("Uploading server in smaller parts...");Host.save();
    Files.writeString(Host.BASE.resolve("creator"),"");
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
