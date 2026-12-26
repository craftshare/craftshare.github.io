package cs;
import com.google.gson.*;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.*;

public class Perf {
  static final String[] MODES={"aikar","zgc","default","custom"};
  static JsonObject read() throws Exception {return JsonParser.parseString(Files.readString(Admin.file("craftshare-server.json"))).getAsJsonObject();}
  static void write(int ram,String mode,String custom) throws Exception {
    var o=read();o.addProperty("ram",ram);o.addProperty("flags",mode);o.addProperty("custom",custom);
    Files.writeString(Admin.file("craftshare-server.json"),o.toString());
  }
  // never more than half of this PC's memory
  static long megabytes(int gb){
    var os=(com.sun.management.OperatingSystemMXBean)ManagementFactory.getOperatingSystemMXBean();
    return Math.min(gb*1024L,os.getTotalMemorySize()/2/1048576);
  }
  static List<String> flags() throws Exception {
    var o=read();long mb=megabytes(o.get("ram").getAsInt());
    String mode=o.has("flags")?o.get("flags").getAsString():"aikar";
    var f=new ArrayList<String>(List.of("-Xmx"+mb+"M"));
    if(mode.equals("aikar")){
      f.add("-Xms"+mb+"M");
      Collections.addAll(f,("-XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:MaxGCPauseMillis=200 -XX:+UnlockExperimentalVMOptions -XX:+DisableExplicitGC -XX:+AlwaysPreTouch "
        +"-XX:G1NewSizePercent=30 -XX:G1MaxNewSizePercent=40 -XX:G1HeapRegionSize=8M -XX:G1ReservePercent=20 -XX:G1HeapWastePercent=5 -XX:G1MixedGCCountTarget=4 "
        +"-XX:InitiatingHeapOccupancyPercent=15 -XX:G1MixedGCLiveThresholdPercent=90 -XX:G1RSetUpdatingPauseTimePercent=5 -XX:SurvivorRatio=32 -XX:+PerfDisableSharedMem -XX:MaxTenuringThreshold=1").split(" "));
    }else if(mode.equals("zgc"))f.add("-XX:+UseZGC");
    else if(mode.equals("custom"))for(String x:o.get("custom").getAsString().trim().split("\\s+"))if(x.startsWith("-X")||x.startsWith("-D"))f.add(x);
    return f;
  }
}
