package cs;
import com.sun.net.httpserver.*;
import net.minecraft.client.gui.screens.Screen;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class Web {
  static HttpServer srv; static final String KEY=UUID.randomUUID().toString(); static Screen home;
  static synchronized void open(Screen from){
    home=from;
    try{
      if(srv==null){srv=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);srv.createContext("/",Web::handle);srv.start();}
      String url="http://127.0.0.1:"+srv.getAddress().getPort()+"/#"+KEY, os=System.getProperty("os.name");
      Host.add("Dashboard: "+url);
      (os.startsWith("Windows")?new ProcessBuilder("rundll32","url.dll,FileProtocolHandler",url):new ProcessBuilder(os.startsWith("Mac")?"open":"xdg-open",url)).start();
    }catch(Exception e){Host.status("Error: "+e.getMessage());}
  }
  static void handle(HttpExchange x) throws IOException {
    int code=200;byte[] out;
    try{
      String path=x.getRequestURI().getPath(), q=x.getRequestURI().getQuery();
      if(!("127.0.0.1:"+srv.getAddress().getPort()).equals(x.getRequestHeaders().getFirst("Host")))throw new IOException("Bad host");
      if(path.equals("/")){x.getResponseHeaders().set("Content-Type","text/html; charset=utf-8");out=PAGE.getBytes(StandardCharsets.UTF_8);}
      else{
        if(!KEY.equals(x.getRequestHeaders().getFirst("X-Key")))throw new IOException("Open the dashboard from the game again");
        out=api(path,q==null?"":q.substring(2),x);
      }
    }catch(Exception e){code=400;out=String.valueOf(e.getMessage()).getBytes();}
    x.sendResponseHeaders(code,out.length==0?-1:out.length);
    if(out.length>0)x.getResponseBody().write(out);
    x.close();
  }
  static byte[] api(String path,String arg,HttpExchange x) throws Exception {
    Path root=Host.BASE.resolve("server").toAbsolutePath().normalize(), p=root.resolve(arg).normalize();
    if(!p.startsWith(root))throw new IOException("Outside the server folder");
    boolean edit=Host.hosting&&Admin.op();
    if(path.equals("/log"))return String.join("\n",Host.lines()).getBytes();
    if(path.equals("/list")){
      if(!Files.isDirectory(p))throw new IOException("No files on this PC yet. Start the server once");
      var s=new StringBuilder();
      try(var l=Files.list(p)){for(Path f:l.sorted().toList())s.append(f.getFileName()).append(Files.isDirectory(f)?"/":"").append('\n');}
      return s.toString().getBytes();
    }
    if(path.equals("/read")){
      if(Files.size(p)>500000)throw new IOException("Too big to edit here");
      return Files.readString(p).getBytes(StandardCharsets.UTF_8);
    }
    if(!x.getRequestMethod().equals("POST"))throw new IOException("Not found");
    if(path.equals("/start"))Host.join(home,Host.DOMAIN,null);
    else if(path.equals("/stop")||path.equals("/restart")){if(!Admin.op())throw new IOException("Only OPs can do that");Admin.power(path.substring(1));}
    else if(path.equals("/cmd")){if(!Admin.op())throw new IOException("Only OPs can do that");Host.command(arg);}
    else{
      if(!edit)throw new IOException("Read only: you need to be hosting as OP to change files");
      if(p.equals(root))throw new IOException("Pick a file");
      if(path.equals("/write"))Files.copy(x.getRequestBody(),p,StandardCopyOption.REPLACE_EXISTING);
      else if(path.equals("/delete"))Files.delete(p);
      else throw new IOException("Not found");
    }
    return new byte[0];
  }
  static final String PAGE="""
<!doctype html><meta charset="utf-8"><title>CraftShare</title><style>
body{margin:0 auto;max-width:900px;padding:16px;font:15px system-ui;background:#16181d;color:#e8e8e8}
button,input,textarea{font:inherit;background:#262a33;color:inherit;border:1px solid #3a404d;border-radius:6px;padding:7px 14px}
button{cursor:pointer}nav{display:flex;gap:8px;justify-content:center;margin-bottom:12px}.on{background:#3b6fd4}
pre,textarea{width:100%;box-sizing:border-box;height:60vh;overflow:auto;background:#0e1014;padding:10px}
#list div{display:flex;justify-content:space-between;padding:6px;border-bottom:1px solid #2a2e37;cursor:pointer}#msg{color:#f0b35a;text-align:center}
</style>
<nav><button id="t0" onclick="tab(0)">Console</button><button id="t1" onclick="tab(1)">Files</button></nav><div id="msg"></div>
<section id="s0"><nav><button onclick="post('start')">Start</button><button onclick="post('stop')">Stop</button><button onclick="post('restart')">Restart</button></nav>
<pre id="log"></pre><input id="cmd" style="width:100%;box-sizing:border-box" placeholder="Type a command and press Enter"></section>
<section id="s1"><nav><button onclick="up()">Up</button><button onclick="edit('server.properties')">Server settings</button><button onclick="up2.click()">Upload here</button><input type="file" id="up2" multiple hidden></nav>
<b id="where"></b><div id="list"></div><div id="ed" hidden><textarea id="text"></textarea><nav><button onclick="save()">Save</button><button onclick="show()">Close</button></nav></div></section>
<script>
const $=id=>document.getElementById(id);let dir='',file='';
async function api(n,a='',body,method){const r=await fetch('/'+n+'?a='+encodeURIComponent(a),{method:method||'GET',body,headers:{'X-Key':location.hash.slice(1)}});const t=await r.text();if(!r.ok){$('msg').textContent=t;throw t}return t}
const post=(n,a,b)=>{$('msg').textContent='';return api(n,a,b,'POST')};
function tab(i){$('msg').textContent='';for(const n of [0,1]){$('s'+n).hidden=n!=i;$('t'+n).className=n==i?'on':''}if(i)show()}
async function show(){$('ed').hidden=true;$('list').hidden=false;$('where').textContent='/'+dir;$('list').replaceChildren();
for(const n of (await api('list',dir)).split('\\n').filter(Boolean)){const row=document.createElement('div');row.textContent=n;
row.onclick=()=>{if(n.endsWith('/')){dir+=n;show()}else edit(dir+n)};
if(!n.endsWith('/')){const b=document.createElement('button');b.textContent='Delete';b.onclick=async e=>{e.stopPropagation();if(b.textContent=='Sure?'){await post('delete',dir+n);show()}else b.textContent='Sure?'};row.append(b)}
$('list').append(row)}}
async function edit(f){if(/\\.(jar|zip|dat|dat_old|mca|png|gz|lock)$/.test(f)){$('msg').textContent='That file is not text';return}
$('text').value=await api('read',f);file=f;$('list').hidden=true;$('ed').hidden=false;$('where').textContent='/'+f}
async function save(){await post('write',file,$('text').value);$('msg').textContent='Saved. Restart to apply'}
function up(){dir=dir.replace(/[^\\/]+\\/$/,'');show()}
$('up2').onchange=async e=>{for(const f of e.target.files)await post('write',dir+f.name,f);e.target.value='';show()};
$('cmd').onkeydown=e=>{if(e.key=='Enter'){post('cmd',e.target.value.replace(/^\\//,''));e.target.value=''}};
setInterval(async()=>{if($('s0').hidden)return;const l=$('log'),end=l.scrollTop+l.clientHeight>=l.scrollHeight-20;l.textContent=await api('log');if(end)l.scrollTop=l.scrollHeight},1000);
tab(0);
</script>
""";
}
