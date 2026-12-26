package cs;
import com.google.gson.*;
import net.minecraft.client.Minecraft;
import java.net.URI;
import java.net.http.*;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;

public class Net {
  static final String SERVICE="https://craftshare.craftshare.workers.dev";
  static volatile String result="";
  static HttpResponse<String> post(String url,JsonObject body) throws Exception {
    return Host.HTTP.send(HttpRequest.newBuilder(URI.create(url)).header("Content-Type","application/json")
      .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(),HttpResponse.BodyHandlers.ofString());
  }
  static byte[] pem(String s){return Base64.getMimeDecoder().decode(s.replaceAll("-----[^-]+-----",""));}
  static void test(){
    result="Signing in...";
    new Thread(()->{try{
      var u=Minecraft.getInstance().getUser();
      // the access token goes to Mojang only, never to the CraftShare service
      var a=Host.HTTP.send(HttpRequest.newBuilder(URI.create("https://api.minecraftservices.com/player/certificates"))
        .header("Authorization","Bearer "+u.getAccessToken()).POST(HttpRequest.BodyPublishers.noBody()).build(),HttpResponse.BodyHandlers.ofString());
      if(a.statusCode()!=200){result="Mojang key request failed: HTTP "+a.statusCode();return;}
      var c=JsonParser.parseString(a.body()).getAsJsonObject();var pair=c.getAsJsonObject("keyPair");
      var key=KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(pem(pair.get("privateKey").getAsString())));
      String uuid=u.getProfileId().toString().replace("-","");long time=System.currentTimeMillis();
      var sig=Signature.getInstance("SHA256withRSA");sig.initSign(key);sig.update(("craftshare:"+uuid+":"+time).getBytes());
      var login=new JsonObject();login.addProperty("uuid",uuid);login.addProperty("name",u.getName());
      login.addProperty("expires",Instant.parse(c.get("expiresAt").getAsString()).toEpochMilli());login.addProperty("time",time);
      login.addProperty("key",Base64.getEncoder().encodeToString(pem(pair.get("publicKey").getAsString())));
      login.addProperty("mojang",c.get("publicKeySignatureV2").getAsString());
      login.addProperty("proof",Base64.getEncoder().encodeToString(sig.sign()));
      var b=post(SERVICE+"/login",login);
      var o=JsonParser.parseString(b.body()).getAsJsonObject();
      result=b.statusCode()==200?"Signed in as "+o.get("name").getAsString():"Service said "+b.statusCode()+": "+o.get("error").getAsString();
    }catch(Exception e){e.printStackTrace();result="Failed: "+e.getMessage();}
    System.out.println("[CraftShare] "+result);},"craftshare-login").start();
  }
}
