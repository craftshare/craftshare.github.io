package cs;
import com.google.gson.*;
import net.minecraft.client.Minecraft;
import java.net.URI;
import java.net.http.*;
import java.util.UUID;

public class Net {
  static final String SERVICE="https://craftshare.craftshare.workers.dev";
  static volatile String result="";
  static HttpResponse<String> post(String url,JsonObject body) throws Exception {
    return Host.HTTP.send(HttpRequest.newBuilder(URI.create(url)).header("Content-Type","application/json")
      .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(),HttpResponse.BodyHandlers.ofString());
  }
  static void test(){
    result="Signing in...";
    new Thread(()->{try{
      var u=Minecraft.getInstance().getUser();
      String id=UUID.randomUUID().toString().replace("-","");
      // the Minecraft access token goes to Mojang only, never to the CraftShare service
      var join=new JsonObject();join.addProperty("accessToken",u.getAccessToken());
      join.addProperty("selectedProfile",u.getProfileId().toString().replace("-",""));join.addProperty("serverId",id);
      var a=post("https://sessionserver.mojang.com/session/minecraft/join",join);
      if(a.statusCode()!=204){result="Mojang join failed: HTTP "+a.statusCode();return;}
      var login=new JsonObject();login.addProperty("name",u.getName());login.addProperty("serverId",id);
      var b=post(SERVICE+"/login",login);
      var o=JsonParser.parseString(b.body()).getAsJsonObject();
      result=b.statusCode()==200?"Signed in as "+o.get("name").getAsString():"Service said "+b.statusCode()+": "+o.get("error").getAsString();
    }catch(Exception e){e.printStackTrace();result="Failed: "+e.getMessage();}
    System.out.println("[CraftShare] "+result);},"craftshare-login").start();
  }
}
