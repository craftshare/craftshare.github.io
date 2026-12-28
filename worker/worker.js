const SCHEMA = [
  "CREATE TABLE IF NOT EXISTS grants(server TEXT, uuid TEXT, role TEXT, PRIMARY KEY(server,uuid))",
  "CREATE TABLE IF NOT EXISTS allowed(uuid TEXT PRIMARY KEY, name TEXT)",
  "CREATE TABLE IF NOT EXISTS sessions(token TEXT PRIMARY KEY, uuid TEXT, name TEXT, exp INTEGER)",
  "CREATE TABLE IF NOT EXISTS servers(id TEXT PRIMARY KEY, name TEXT, visibility TEXT, host TEXT, address TEXT, seen INTEGER DEFAULT 0)",
  "CREATE TABLE IF NOT EXISTS members(server TEXT, who TEXT, name TEXT, role TEXT, PRIMARY KEY(server,who))",
  "CREATE TABLE IF NOT EXISTS reports(server TEXT, uuid TEXT, reason TEXT, PRIMARY KEY(server,uuid))",
  "CREATE TABLE IF NOT EXISTS app_accounts(username TEXT PRIMARY KEY, uuid TEXT UNIQUE, app_hash TEXT UNIQUE, salt TEXT, password_hash TEXT, iterations INTEGER)",
];
const RANK = { banned: -1, request: 0, player: 1, host: 2, op: 3, owner: 4 };
const VIS = ["private", "request", "open"];
const json = (o, status = 200) => Response.json(o, { status });
class Fail extends Error { constructor(status, msg) { super(msg); this.status = status; } }
const need = (ok, status, msg) => { if (!ok) throw new Fail(status, msg); };
let ready;

export default {
  async fetch(req, env) {
    try {
      ready ??= env.DB.batch(SCHEMA.map((s) => env.DB.prepare(s)));
      await ready;
      return await route(req, env);
    } catch (e) {
      if (!e.status) console.error(e);
      return json({ error: e.status ? e.message : "Server error" }, e.status || 500);
    }
  },
};

async function route(req, env) {
  const url = new URL(req.url), m = req.method;
  const [a, id, b, ...rest] = url.pathname.slice(1).split("/");
  const q = (sql, ...v) => env.DB.prepare(sql).bind(...v);
  const now = Math.floor(Date.now() / 1000);
  const body = async () => { try { return await req.json(); } catch { throw new Fail(400, "Bad request"); } };

  // Sign-in: Mojang signs a key for each player. The player signs with it; no call to Mojang from here.
  if (a === "login" && m === "POST") {
    const p = await body();
    need(/^[0-9a-f]{32}$/.test(p.uuid) && /^\w{1,16}$/.test(p.name), 400, "Bad login");
    need(p.expires > Date.now() && Math.abs(Date.now() - p.time) < 300000, 401, "Expired: check your PC clock");
    need(env.MOJANG_KEYS, 500, "MOJANG_KEYS is not set");
    const bytes = (x) => Uint8Array.from(atob(x), (c) => c.charCodeAt(0));
    const verify = async (key, hash, sig, data) => {
      const k = await crypto.subtle.importKey("spki", bytes(key), { name: "RSASSA-PKCS1-v1_5", hash }, false, ["verify"]);
      return crypto.subtle.verify("RSASSA-PKCS1-v1_5", k, bytes(sig), data);
    };
    const pub = bytes(p.key), signed = new Uint8Array(24 + pub.length);
    signed.set(p.uuid.match(/../g).map((h) => parseInt(h, 16)));
    new DataView(signed.buffer).setBigInt64(16, BigInt(p.expires));
    signed.set(pub, 24);
    let genuine = false;
    for (const k of JSON.parse(env.MOJANG_KEYS).playerCertificateKeys) genuine ||= await verify(k.publicKey, "SHA-1", p.mojang, signed);
    need(genuine, 401, "Not a Mojang key");
    const proof = new TextEncoder().encode(`craftshare:${url.hostname}:${p.uuid}:${p.time}`);
    need(await verify(p.key, "SHA-256", p.proof, proof), 401, "Bad signature");
    const token = crypto.randomUUID() + crypto.randomUUID();
    // only the uuid is proven; the name is for display and never grants anything
    await q("INSERT INTO sessions VALUES(?,?,?,?)", token, p.uuid, p.name, now + 30 * 86400).run();
    return json({ token, uuid: p.uuid, name: p.name });
  }

  // Windows app accounts are provisioned by the group owner. The returned app ID is a per-user secret.
  if (a === "app" && id === "accounts" && m === "POST") {
    need(env.APP_ADMIN_KEY && req.headers.get("X-App-Admin") === env.APP_ADMIN_KEY, 403, "Only the app account administrator can issue accounts");
    const p = await body();
    need(typeof p.username === "string" && /^\w{1,16}$/.test(p.username), 400, "Username must be 1 to 16 letters, numbers, or underscores");
    need(typeof p.password === "string" && p.password.length >= 10 && p.password.length <= 256, 400, "Password must be 10 to 256 characters");
    const server = p.server == null || p.server === "" ? null : String(p.server);
    need(server === null || /^state(-\d+)?$/.test(server), 400, "Bad server");
    const uuid = crypto.randomUUID().replaceAll("-", "");
    const bytes = crypto.getRandomValues(new Uint8Array(32));
    const appId = Array.from(bytes, (x) => x.toString(16).padStart(2, "0")).join("");
    const salt = crypto.getRandomValues(new Uint8Array(16));
    const b64 = (x) => btoa(String.fromCharCode(...x));
    const iterations = 210000;
    const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(p.password), "PBKDF2", false, ["deriveBits"]);
    const bits = await crypto.subtle.deriveBits({ name: "PBKDF2", hash: "SHA-256", salt, iterations }, key, 256);
    const passwordHash = b64(new Uint8Array(bits));
    const appHash = Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(appId))), (x) => x.toString(16).padStart(2, "0")).join("");
    try {
      const batch = [q("INSERT INTO app_accounts VALUES(?,?,?,?,?,?)", p.username, uuid, appHash, b64(salt), passwordHash, iterations)];
      if (server) batch.push(q("INSERT INTO grants VALUES(?,?, 'host')", server, uuid));
      await env.DB.batch(batch);
    } catch {
      throw new Fail(409, "That username is already registered");
    }
    return json({ username: p.username, uuid, appId, server, role: server ? "host" : null }, 201);
  }
  if (a === "app" && id === "login" && m === "POST") {
    const p = await body();
    need(typeof p.username === "string" && typeof p.password === "string" && typeof p.appId === "string", 400, "Enter your username, password, and app ID");
    const account = await q("SELECT * FROM app_accounts WHERE username=?", p.username).first();
    need(account, 401, "Username, password, or app ID is incorrect");
    const appHash = Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(p.appId))), (x) => x.toString(16).padStart(2, "0")).join("");
    const salt = Uint8Array.from(atob(account.salt), (c) => c.charCodeAt(0));
    const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(p.password), "PBKDF2", false, ["deriveBits"]);
    const bits = await crypto.subtle.deriveBits({ name: "PBKDF2", hash: "SHA-256", salt, iterations: account.iterations }, key, 256);
    const passwordHash = btoa(String.fromCharCode(...new Uint8Array(bits)));
    need(appHash === account.app_hash && passwordHash === account.password_hash, 401, "Username, password, or app ID is incorrect");
    const token = crypto.randomUUID() + crypto.randomUUID();
    await q("INSERT INTO sessions VALUES(?,?,?,?)", token, account.uuid, p.username, now + 30 * 86400).run();
    return json({ token, uuid: account.uuid, name: p.username });
  }

  const me = await q("SELECT uuid,name FROM sessions WHERE token=? AND exp>?", (req.headers.get("Authorization") || "").slice(7), now).first();
  need(me, 401, "Sign in again");

  // Anyone can make servers. Each one is only open to its creator and the people they add.
  const boss = me.uuid === env.OWNER_UUID;
  const roleOn = async (srv) => boss ? "owner" : (await q("SELECT role FROM grants WHERE server=? AND uuid=?", srv, me.uuid).first())?.role;
  if (a === "role" && m === "GET") {
    const server = url.searchParams.get("server") || "";
    need(/^state(-\d+)?$/.test(server), 400, "Bad server");
    const role = await roleOn(server);
    need(role, 403, "You are not on this server");
    return json({ role });
  }
  if (a === "allow") {
    const { uuid, server, remove } = await body();
    need(/^[0-9a-f]{32}$/.test(uuid) && /^state(-\d+)?$/.test(server), 400, "Bad player or server");
    need((await roleOn(server)) === "owner", 403, "Only this server's owner can do that");
    if (remove) await q("DELETE FROM grants WHERE server=? AND uuid=? AND role!='owner'", server, uuid).run();
    else await q("INSERT OR IGNORE INTO grants VALUES(?,?,'member')", server, uuid).run();
    return json({ ok: true });
  }
  if (a === "gh" || a === "gh-upload") {
    const path = [id, b, ...rest].filter(Boolean).join("/");
    const srv = req.headers.get("X-Server") || "";
    need(/^state(-\d+)?$/.test(srv), 400, "Update the CraftShare mod");
    const api = `https://api.github.com/repos/${env.REPO}`;
    const gh = { Authorization: "Bearer " + env.GITHUB_TOKEN, "User-Agent": "CraftShare", Accept: "application/vnd.github+json" };
    const reply = (text, status) => new Response(text.replaceAll(api, url.origin + "/gh"), { status, headers: { "Content-Type": "application/json" } });
    const upload = a === "gh-upload";

    if (!upload && path === "releases" && m === "GET") {
      const r = await fetch(api + "/releases?per_page=100", { headers: gh });
      need(r.ok, 502, "GitHub refused the owner's token");
      const mine = new Set((await q("SELECT server FROM grants WHERE uuid=?", me.uuid).all()).results.map((x) => x.server));
      return reply(JSON.stringify((await r.json()).filter((x) => boss || mine.has(x.tag_name))), 200);
    }
    if (!upload && path === "releases" && m === "POST") {
      const { tag_name, name } = await body();
      need(tag_name === srv && /^state-\d+$/.test(srv), 400, "Bad server");
      need(!(await q("SELECT 1 x FROM grants WHERE server=?", srv).first()), 409, "Server exists");
      const r = await fetch(api + "/releases", { method: "POST", headers: gh, body: JSON.stringify({ tag_name, name: String(name).slice(0, 32) }) });
      need(r.status !== 401, 502, "The owner's GitHub token was refused");
      if (r.ok) await q("INSERT INTO grants VALUES(?,?,'owner')", srv, me.uuid).run();
      return reply(await r.text(), r.status);
    }

    need(await roleOn(srv), 403, "You are not on this server. Your ID: " + me.uuid);
    const suffix = srv === "state" ? "" : "-" + srv;
    // asset and upload paths must belong to this server's own release
    const release = async () => { const r = await fetch(`${api}/releases/tags/${srv}`, { headers: gh }); need(r.ok, 404, "No such server"); return r.json(); };
    if (!upload && path === "servers" && m === "DELETE") {
      need((await roleOn(srv)) === "owner", 403, "Only the server owner can delete it");
      const current = await release();
      const gone = await fetch(`${api}/releases/${current.id}`, { method: "DELETE", headers: gh });
      need(gone.status === 204, 502, "GitHub could not delete the release");
      const ref = await fetch(`${api}/git/refs/tags/${encodeURIComponent(srv)}`, { method: "DELETE", headers: gh });
      need(ref.status === 204 || ref.status === 404, 502, "Release deleted, but GitHub could not remove its tag");
      await q("DELETE FROM grants WHERE server=?", srv).run();
      return new Response(null, { status: 204 });
    }
    const rename = path.match(/^releases\/(\d+)$/);
    if (!upload && rename && m === "PATCH") {
      need((await roleOn(srv)) === "owner", 403, "Only the server owner can rename it");
      const current = await release(); need(String(current.id) === rename[1], 404, "No such server");
      const { name } = await body();
      need(typeof name === "string" && name.trim().length > 0 && name.trim().length <= 32, 400, "Name must be 1 to 32 characters");
      const r = await fetch(`${api}/releases/${current.id}`, { method: "PATCH", headers: { ...gh, "Content-Type": "application/json" }, body: JSON.stringify({ name: name.trim() }) });
      need(r.ok, 502, "GitHub could not rename the release");
      return reply(await r.text(), r.status);
    }
    const asset = path.match(/^releases\/assets\/(\d+)$/);
    let ok;
    if (upload) {
      const up = path.match(/^releases\/(\d+)\/assets$/);
      ok = m === "POST" && up && String((await release()).id) === up[1];
    } else if (asset) ok = ["GET", "DELETE"].includes(m) && (await release()).assets.some((x) => String(x.id) === asset[1]);
    else if (path === `releases/tags/${srv}`) ok = m === "GET";
    else ok = ["GET", "PUT", "DELETE"].includes(m) && (path === `contents/lock${suffix}.json` || path === `contents/request${suffix}.json`);
    need(ok, 403, "Not allowed");

    const headers = { ...gh };
    if (req.headers.get("Accept") === "application/octet-stream") headers.Accept = "application/octet-stream";
    for (const h of ["Content-Type", "Content-Length"]) if (req.headers.get(h)) headers[h] = req.headers.get(h);
    const target = (upload ? `https://uploads.github.com/repos/${env.REPO}` : api) + "/" + path + url.search;
    const r = await fetch(target, { method: m, headers, body: m === "GET" ? undefined : req.body, redirect: "manual", duplex: "half" });
    if (r.status === 302) return new Response(null, { status: 302, headers: { Location: r.headers.get("Location") } });
    need(r.status !== 401, 502, "The owner's GitHub token was refused");
    if (r.status === 204) return new Response(null, { status: 204 });
    return reply(await r.text(), r.status);
  }
  if (a === "mine") return json((await q("SELECT s.id,s.name,s.visibility,m.role,s.seen>? online FROM members m JOIN servers s ON s.id=m.server WHERE m.who=? AND m.role!='banned'", now - 180, me.uuid).all()).results);
  if (a === "public") return json((await q("SELECT id,name,visibility,seen>? online FROM servers WHERE visibility!='private' AND id NOT IN (SELECT server FROM members WHERE who=? AND role='banned') ORDER BY online DESC LIMIT 100", now - 180, me.uuid).all()).results);
  need(a === "servers", 404, "Not found");

  if (!id && m === "POST") {
    const { name, visibility } = await body();
    need(typeof name === "string" && name.trim() && name.length <= 40 && VIS.includes(visibility), 400, "Bad name or visibility");
    const sid = crypto.randomUUID();
    await env.DB.batch([
      q("INSERT INTO servers(id,name,visibility) VALUES(?,?,?)", sid, name.trim(), visibility),
      q("INSERT INTO members VALUES(?,?,?,'owner')", sid, me.uuid, me.name),
    ]);
    return json({ id: sid });
  }

  const s = await q("SELECT * FROM servers WHERE id=?", id).first();
  need(s, 404, "No such server");
  const role = (await q("SELECT role FROM members WHERE server=? AND who=?", id, me.uuid).first())?.role;
  const rank = RANK[role] ?? 0;
  need(rank >= 0, 403, "You are blocked from this server");
  const least = (r) => need(rank >= RANK[r], 403, "Needs " + r);
  const online = s.seen > now - 180;

  if (b === "join") {
    if (s.visibility !== "open") least("player");
    return json({ address: online ? s.address : null, canHost: rank >= RANK.host });
  }
  if (b === "request" && m === "POST") {
    need(s.visibility === "request", 403, "Not taking requests");
    await q("INSERT OR IGNORE INTO members VALUES(?,?,?,'request')", id, me.uuid, me.name).run();
    return json({ ok: true });
  }
  if (b === "report" && m === "POST") {
    const { reason } = await body();
    await q("INSERT OR REPLACE INTO reports VALUES(?,?,?)", id, me.uuid, String(reason).slice(0, 300)).run();
    return json({ ok: true });
  }
  if (b === "leave" && m === "POST") {
    need(role && role !== "owner", 400, "Owners delete the server instead");
    await q("DELETE FROM members WHERE server=? AND who=?", id, me.uuid).run();
    return json({ ok: true });
  }
  if (b === "members") {
    least("op");
    if (m === "GET") return json((await q("SELECT name,role FROM members WHERE server=?", id).all()).results);
    const { name, uuid, role: next } = await body();
    need(/^\w{1,16}$/.test(name) && /^[0-9a-f]{32}$/.test(uuid) && (next === "none" || next in RANK) && next !== "owner", 400, "Bad name or role");
    const t = await q("SELECT who,role FROM members WHERE server=? AND who=?", id, uuid).first();
    // you can only change people below you, to a role below yours
    need((RANK[t?.role] ?? 0) < rank && (RANK[next] ?? 0) < rank, 403, "Not allowed");
    if (next === "none") await q("DELETE FROM members WHERE server=? AND who=?", id, uuid).run();
    else await q("INSERT OR REPLACE INTO members VALUES(?,?,?,?)", id, uuid, name, next).run();
    return json({ ok: true });
  }
  if (b === "lock") {
    least("host");
    if (m === "DELETE") {
      await q("UPDATE servers SET host=NULL,address=NULL,seen=0 WHERE id=? AND host=?", id, me.uuid).run();
      return json({ ok: true });
    }
    const { address } = await body();
    const r = await q("UPDATE servers SET host=?,address=?,seen=? WHERE id=? AND (host IS NULL OR host=? OR seen<=?)", me.uuid, String(address || "").slice(0, 100), now, id, me.uuid, now - 180).run();
    need(r.meta.changes === 1, 409, "Someone else is hosting");
    return json({ ok: true });
  }
  if (b === "files") {
    least("host");
    const name = rest.join("/");
    if (!name) return json((await env.FILES.list({ prefix: id + "/" })).objects.map((o) => ({ name: o.key.slice(id.length + 1), size: o.size })));
    need(/^[\w.-]{1,100}$/.test(name), 400, "Bad file name");
    if (m === "GET") {
      const o = await env.FILES.get(`${id}/${name}`);
      need(o, 404, "No such file");
      return new Response(o.body);
    }
    need(s.host === me.uuid && online, 409, "Only the current host can change files");
    if (m === "PUT") await env.FILES.put(`${id}/${name}`, req.body);
    else await env.FILES.delete(`${id}/${name}`);
    return json({ ok: true });
  }
  if (!b && m === "PATCH") {
    least("owner");
    const { visibility } = await body();
    need(VIS.includes(visibility), 400, "Bad visibility");
    await q("UPDATE servers SET visibility=? WHERE id=?", visibility, id).run();
    return json({ ok: true });
  }
  if (!b && m === "DELETE") {
    least("owner");
    const list = await env.FILES.list({ prefix: id + "/" });
    if (list.objects.length) await env.FILES.delete(list.objects.map((o) => o.key));
    await env.DB.batch([q("DELETE FROM servers WHERE id=?", id), q("DELETE FROM members WHERE server=?", id), q("DELETE FROM reports WHERE server=?", id)]);
    return json({ ok: true });
  }
  throw new Fail(404, "Not found");
}
