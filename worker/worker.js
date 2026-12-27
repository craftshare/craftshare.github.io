let ready;
const fail=(status,msg)=>{throw Object.assign(new Error(msg),{status});};
const need=(ok,status,msg)=>ok||fail(status,msg);
const bytes=x=>Uint8Array.from(atob(x),c=>c.charCodeAt(0));
async function verify(key,hash,sig,data){
  const k=await crypto.subtle.importKey("spki",bytes(key),{name:"RSASSA-PKCS1-v1_5",hash},false,["verify"]);
  return crypto.subtle.verify("RSASSA-PKCS1-v1_5",k,bytes(sig),data);
}
export default {async fetch(req,env){
  try{
    ready??=env.DB.batch(["CREATE TABLE IF NOT EXISTS grants(server TEXT, uuid TEXT, role TEXT, PRIMARY KEY(server,uuid))",
      "CREATE TABLE IF NOT EXISTS sessions(token TEXT PRIMARY KEY, uuid TEXT, name TEXT, exp INTEGER)"].map(s=>env.DB.prepare(s)));
    await ready;
    return await route(req,env);
  }catch(e){if(!e.status)console.error(e);return Response.json({error:e.status?e.message:"Server error"},{status:e.status||500});}
}};
async function route(req,env){
  const url=new URL(req.url),m=req.method,[a,...parts]=url.pathname.slice(1).split("/");
  const q=(sql,...v)=>env.DB.prepare(sql).bind(...v),now=Math.floor(Date.now()/1000);
  if(a==="login"&&m==="POST"){
    const p=await req.json();
    need(/^[0-9a-f]{32}$/.test(p.uuid)&&/^\w{1,16}$/.test(p.name),400,"Bad login");
    need(p.expires>Date.now()&&Math.abs(Date.now()-p.time)<300000,401,"Expired: check your PC clock");
    const pub=bytes(p.key),signed=new Uint8Array(24+pub.length);
    signed.set(p.uuid.match(/../g).map(h=>parseInt(h,16)));
    new DataView(signed.buffer).setBigInt64(16,BigInt(p.expires));signed.set(pub,24);
    let genuine=false;
    for(const k of JSON.parse(env.MOJANG_KEYS).playerCertificateKeys)genuine||=await verify(k.publicKey,"SHA-1",p.mojang,signed);
    need(genuine,401,"Not a Mojang key");
    // the host is signed too, so another group cannot replay this sign-in here
    need(await verify(p.key,"SHA-256",p.proof,new TextEncoder().encode(`craftshare:${url.hostname}:${p.uuid}:${p.time}`)),401,"Bad signature");
    const token=crypto.randomUUID()+crypto.randomUUID();
    await q("INSERT INTO sessions VALUES(?,?,?,?)",token,p.uuid,p.name,now+30*86400).run();
    return Response.json({token});
  }
  const me=await q("SELECT uuid FROM sessions WHERE token=? AND exp>?",(req.headers.get("Authorization")||"").slice(7),now).first();
  need(me,401,"Sign in again");
  const boss=me.uuid===env.OWNER_UUID;
  const roleOn=async s=>boss?"owner":(await q("SELECT role FROM grants WHERE server=? AND uuid=?",s,me.uuid).first())?.role;
  const valid=s=>/^state(-\d+)?$/.test(s);
  if(a==="allow"){
    const {uuid,server,remove}=await req.json();
    need(/^[0-9a-f]{32}$/.test(uuid)&&valid(server),400,"Bad player or server");
    need(await roleOn(server)==="owner",403,"Only this server's owner can do that");
    await (remove?q("DELETE FROM grants WHERE server=? AND uuid=? AND role!='owner'",server,uuid):q("INSERT OR IGNORE INTO grants VALUES(?,?,'member')",server,uuid)).run();
    return Response.json({ok:true});
  }
  need(a==="gh"||a==="gh-upload",404,"Not found");
  const path=parts.join("/"),srv=req.headers.get("X-Server")||"",upload=a==="gh-upload";
  need(valid(srv),400,"Update the CraftShare mod");
  const api=`https://api.github.com/repos/${env.REPO}`;
  const gh={Authorization:"Bearer "+env.GITHUB_TOKEN,"User-Agent":"CraftShare",Accept:"application/vnd.github+json"};
  const reply=(text,status)=>new Response(text.replaceAll(api,url.origin+"/gh"),{status,headers:{"Content-Type":"application/json"}});
  if(!upload&&path==="releases"&&m==="GET"){
    const r=await fetch(api+"/releases?per_page=100",{headers:gh});
    need(r.ok,502,"GitHub refused the owner's token");
    const mine=new Set((await q("SELECT server FROM grants WHERE uuid=?",me.uuid).all()).results.map(x=>x.server));
    return reply(JSON.stringify((await r.json()).filter(x=>boss||mine.has(x.tag_name))),200);
  }
  if(!upload&&path==="releases"&&m==="POST"){
    const {tag_name,name}=await req.json();
    need(tag_name===srv&&/^state-\d+$/.test(srv),400,"Bad server");
    need(!await q("SELECT 1 x FROM grants WHERE server=?",srv).first(),409,"Server exists");
    const n=await q("SELECT COUNT(*) total, SUM(uuid=?) mine FROM grants WHERE role='owner'",me.uuid).first();
    need(boss||(n.total<30&&(n.mine||0)<3),403,"Server limit reached");
    const r=await fetch(api+"/releases",{method:"POST",headers:gh,body:JSON.stringify({tag_name,name:String(name).slice(0,32)})});
    need(r.status!==401,502,"The owner's GitHub token was refused");
    if(r.ok)await q("INSERT INTO grants VALUES(?,?,'owner')",srv,me.uuid).run();
    return reply(await r.text(),r.status);
  }
  need(await roleOn(srv),403,"You are not on this server. Your ID: "+me.uuid);
  const suffix=srv==="state"?"":"-"+srv;
  const release=async()=>{const r=await fetch(`${api}/releases/tags/${srv}`,{headers:gh});need(r.ok,404,"No such server");return r.json();};
  if(!upload&&path==="servers"&&m==="DELETE"){
    need(await roleOn(srv)==="owner",403,"Only the server owner can delete it");
    const current=await release();
    const gone=await fetch(`${api}/releases/${current.id}`,{method:"DELETE",headers:gh});
    need(gone.status===204,502,"GitHub could not delete the release");
    const ref=await fetch(`${api}/git/refs/tags/${encodeURIComponent(srv)}`,{method:"DELETE",headers:gh});
    need(ref.status===204||ref.status===404,502,"Release deleted, but GitHub could not remove its tag");
    await q("DELETE FROM grants WHERE server=?",srv).run();
    return new Response(null,{status:204});
  }
  const rename=path.match(/^releases\/(\d+)$/);
  if(!upload&&rename&&m==="PATCH"){
    need(await roleOn(srv)==="owner",403,"Only the server owner can rename it");
    const current=await release();need(String(current.id)===rename[1],404,"No such server");
    const {name}=await req.json();need(typeof name==="string"&&name.trim().length>0&&name.trim().length<=32,400,"Name must be 1 to 32 characters");
    const r=await fetch(`${api}/releases/${current.id}`,{method:"PATCH",headers:{...gh,"Content-Type":"application/json"},body:JSON.stringify({name:name.trim()})});
    need(r.ok,502,"GitHub could not rename the release");
    return reply(await r.text(),r.status);
  }
  const asset=path.match(/^releases\/assets\/(\d+)$/);
  let ok;
  if(upload){const up=path.match(/^releases\/(\d+)\/assets$/);ok=m==="POST"&&up&&String((await release()).id)===up[1];}
  else if(asset)ok=["GET","DELETE"].includes(m)&&(await release()).assets.some(x=>String(x.id)===asset[1]);
  else if(path===`releases/tags/${srv}`)ok=m==="GET";
  else ok=["GET","PUT","DELETE"].includes(m)&&(path===`contents/lock${suffix}.json`||path===`contents/request${suffix}.json`);
  need(ok,403,"Not allowed");
  const headers={...gh};
  if(req.headers.get("Accept")==="application/octet-stream")headers.Accept="application/octet-stream";
  for(const h of ["Content-Type","Content-Length"])if(req.headers.get(h))headers[h]=req.headers.get(h);
  const r=await fetch((upload?`https://uploads.github.com/repos/${env.REPO}`:api)+"/"+path+url.search,{method:m,headers,body:m==="GET"?undefined:req.body,redirect:"manual",duplex:"half"});
  if(r.status===302)return new Response(null,{status:302,headers:{Location:r.headers.get("Location")}});
  need(r.status!==401,502,"The owner's GitHub token was refused");
  if(r.status===204)return new Response(null,{status:204});
  return reply(await r.text(),r.status);
}
