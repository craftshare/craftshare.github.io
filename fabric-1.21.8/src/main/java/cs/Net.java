package cs;
import com.google.gson.*;
import net.minecraft.client.Minecraft;
import java.io.IOException;
import java.net.URI;
import java.util.concurrent.Callable;
import java.net.http.*;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;

public class Net {
  static final java.nio.file.Path GROUP=java.nio.file.Path.of("config/craftshare-group.txt");
  static final String NONE="https://no-group.invalid";
  static volatile String SERVICE=saved();
  static String saved(){try{return java.nio.file.Files.readString(GROUP).trim();}catch(Exception e){return NONE;}}
  static String join(String link){
    link=link.trim().replaceAll("/+$","");
    if(!link.matches("https://[A-Za-z0-9.-]+"))return "Paste a link like https://name.you.workers.dev";
    if(!Host.select("state"))return "Stop your server first";
    try{java.nio.file.Files.createDirectories(GROUP.getParent());java.nio.file.Files.writeString(GROUP,link);}catch(Exception e){return e.getMessage();}
    SERVICE=link;Host.API=link+"/gh";Host.token=null;Host.repo=null;return "Group saved. Press Back, then Refresh";
  }
  static volatile String result="";
  static HttpResponse<String> post(String url,JsonObject body) throws Exception {
    return Host.HTTP.send(HttpRequest.newBuilder(URI.create(url)).header("Content-Type","application/json")
      .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(),HttpResponse.BodyHandlers.ofString());
  }
  static byte[] pem(String s){return Base64.getMimeDecoder().decode(s.replaceAll("-----[^-]+-----",""));}
  static void run(Callable<String> job){
    result="Working...";
    new Thread(()->{try{result=job.call();}catch(Exception e){e.printStackTrace();result=e.getMessage()!=null?e.getMessage():"Can't reach the group. Check the link";}},"craftshare-net").start();
  }
  static void test(){run(()->{if(SERVICE.equals(NONE))return "Join a group first";Host.token=login();String id=Minecraft.getInstance().getUser().getProfileId().toString().replace("-","");
    var mc=Minecraft.getInstance();mc.execute(()->mc.keyboardHandler.setClipboard(id));return "Signed in. Your ID (copied): "+id;});}
  // owner only: the username is looked up from the owner's own PC
  static void allow(String name,boolean remove){run(()->{
    if(!name.matches("\\w{1,16}"))return "Type a username";
    var r=Host.HTTP.send(HttpRequest.newBuilder(URI.create("https://api.mojang.com/users/profiles/minecraft/"+name)).build(),HttpResponse.BodyHandlers.ofString());
    if(r.statusCode()!=200)return "No player found";
    if(Host.token==null)Host.token=login();
    var o=new JsonObject();o.addProperty("uuid",JsonParser.parseString(r.body()).getAsJsonObject().get("id").getAsString());o.addProperty("name",name);o.addProperty("remove",remove);o.addProperty("server",Host.server);
    Host.text(Host.req(SERVICE+"/allow").POST(HttpRequest.BodyPublishers.ofString(o.toString())).build());
    return (remove?"Removed ":"Added ")+name;});}
  static String login() throws Exception {
      var u=Minecraft.getInstance().getUser();
      // the access token goes to Mojang only, never to the CraftShare service
      var a=Host.HTTP.send(HttpRequest.newBuilder(URI.create("https://api.minecraftservices.com/player/certificates"))
        .header("Authorization","Bearer "+u.getAccessToken()).POST(HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString());
      if(a.statusCode()!=200)throw new IOException("Mojang key request failed: HTTP "+a.statusCode());
      var c=JsonParser.parseString(a.body()).getAsJsonObject();var pair=c.getAsJsonObject("keyPair");
      var key=KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(pem(pair.get("privateKey").getAsString())));
      String uuid=u.getProfileId().toString().replace("-","");long time=System.currentTimeMillis();
      var sig=Signature.getInstance("SHA256withRSA");sig.initSign(key);sig.update(("craftshare:"+URI.create(SERVICE).getHost()+":"+uuid+":"+time).getBytes());
      var login=new JsonObject();login.addProperty("uuid",uuid);login.addProperty("name",u.getName());
      login.addProperty("expires",Instant.parse(c.get("expiresAt").getAsString()).toEpochMilli());login.addProperty("time",time);
      login.addProperty("key",Base64.getEncoder().encodeToString(pem(pair.get("publicKey").getAsString())));
      login.addProperty("mojang",c.get("publicKeySignatureV2").getAsString());
      login.addProperty("proof",Base64.getEncoder().encodeToString(sig.sign()));
      var b=post(SERVICE+"/login",login);
      var o=JsonParser.parseString(b.body()).getAsJsonObject();
      if(b.statusCode()!=200)throw new IOException("Sign-in: "+o.get("error").getAsString());
      return o.get("token").getAsString();
  }
}
