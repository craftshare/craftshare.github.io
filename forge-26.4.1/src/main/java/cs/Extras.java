package cs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public class Extras {
  private static final Path CONFIG=Path.of("config/craftshare.properties");
  static synchronized String get(String k){
    var p=new Properties();
    try(var in=Files.newInputStream(CONFIG)){p.load(in);}catch(IOException none){}
    return p.getProperty(k,"");
  }
  static synchronized void set(String k,String v){
    var p=new Properties();
    try(var in=Files.newInputStream(CONFIG)){p.load(in);}catch(IOException none){}
    p.setProperty(k,v);
    try{Files.createDirectories(CONFIG.getParent());try(var out=Files.newOutputStream(CONFIG)){p.store(out,null);}}catch(IOException e){Host.add(e.getMessage());}
  }
  static int idleMinutes(){try{return Integer.parseInt(get("idle"));}catch(Exception e){return 0;}}

  private static final Set<String> online=new HashSet<>();
  private static long since;
  private static final java.util.regex.Pattern JOIN=java.util.regex.Pattern.compile("\\]: (\\w{1,16}) (joined|left) the game$");
  static synchronized void reset(){online.clear();since=0;}
  static synchronized void line(String l){
    if(l.contains("Done ("))since=System.currentTimeMillis();
    var m=JOIN.matcher(l);
    if(!m.find())return;
    if(m.group(2).equals("joined"))online.add(m.group(1));else{online.remove(m.group(1));since=System.currentTimeMillis();}
    if(get("notify").equals("true")&&!m.group(1).equals(Minecraft.getInstance().getUser().getName()))notify(m.group(1)+" "+m.group(2)+" your server");
  }
  static synchronized boolean idle(){
    int min=idleMinutes();
    return min>0&&since>0&&online.isEmpty()&&System.currentTimeMillis()-since>min*60000L;
  }
  // desktop notification; the text is only a username and fixed words
  private static void notify(String text){
    String os=System.getProperty("os.name");
    try{
      if(os.startsWith("Windows"))new ProcessBuilder("powershell","-NoProfile","-Command","Add-Type -AssemblyName System.Windows.Forms;$n=New-Object System.Windows.Forms.NotifyIcon;$n.Icon=[System.Drawing.SystemIcons]::Information;$n.Visible=$true;$n.ShowBalloonTip(4000,'CraftShare','"+text+"',0);Start-Sleep 5;$n.Dispose()").start();
      else if(os.startsWith("Mac"))new ProcessBuilder("osascript","-e","display notification \""+text+"\" with title \"CraftShare\"").start();
      else new ProcessBuilder("notify-send","CraftShare",text).start();
    }catch(IOException e){Host.add("Notification failed: "+e.getMessage());}
  }

  private static boolean started;
  public static void autoStart(Screen screen){
    if(started)return;
    started=true;
    String id=get("auto");
    if(!id.isEmpty()&&!Net.SERVICE.equals(Net.NONE)&&Host.select(id))Host.startBackground(screen);
  }

  // backups: world folders only, kept on the hosting PC, newest five
  static Path folder(){return Host.BASE.resolve("backups");}
  static List<Path> backups(){
    try(var l=Files.list(folder())){return l.filter(p->p.toString().endsWith(".zip")).sorted(Comparator.reverseOrder()).toList();}
    catch(IOException e){return List.of();}
  }
  private static List<Path> worlds(Path server) throws IOException {
    try(var l=Files.list(server)){return l.filter(p->Files.exists(p.resolve("level.dat"))).toList();}
  }
  static void beforeStart(Path server) throws IOException {
    Path marker=Host.BASE.resolve("restore");
    if(Files.exists(marker)){restore(server,folder().resolve(Files.readString(marker)));Files.delete(marker);return;}
    var worlds=worlds(server);
    if(worlds.isEmpty())return;
    Files.createDirectories(folder());
    Path zip=folder().resolve(new java.text.SimpleDateFormat("yyyy-MM-dd HH.mm.ss").format(new Date())+".zip");
    try(var out=new ZipOutputStream(Files.newOutputStream(zip))){
      for(Path w:worlds)try(var files=Files.walk(w)){
        for(Path p:files.filter(Files::isRegularFile).toList()){
          if(p.endsWith("session.lock"))continue;
          out.putNextEntry(new ZipEntry(server.relativize(p).toString().replace('\\','/')));Files.copy(p,out);
        }
      }
    }
    var all=backups();
    for(int i=5;i<all.size();i++)Files.delete(all.get(i));
  }
  private static void restore(Path server,Path zip) throws IOException {
    try(var check=new ZipFile(zip.toFile())){} // fails before anything is deleted if the zip is damaged
    for(Path w:worlds(server))try(var files=Files.walk(w)){
      for(Path p:files.sorted(Comparator.reverseOrder()).toList())Files.delete(p);
    }
    try(var in=new ZipInputStream(Files.newInputStream(zip))){
      for(ZipEntry e;(e=in.getNextEntry())!=null;){
        Path p=server.resolve(e.getName()).normalize();
        if(!p.startsWith(server))throw new IOException("Bad backup");
        Files.createDirectories(p.getParent());Files.copy(in,p,StandardCopyOption.REPLACE_EXISTING);
      }
    }
  }
}
