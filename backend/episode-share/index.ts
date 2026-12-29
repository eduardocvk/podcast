const base = Deno.env.get("SUPABASE_URL") + "/rest/v1/";
const service = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const origin = "https://eduardocvk.github.io";
const headers = { "Access-Control-Allow-Origin": origin, "Access-Control-Allow-Headers": "content-type,x-link-owner",
  "Access-Control-Allow-Methods":"GET,POST,DELETE,OPTIONS", "Cache-Control":"no-store" };
const reply = (value:unknown,status=200) => Response.json(value,{status,headers});
const error = (text:string,status=400) => reply({error:text},status);
async function digest(value:string) {
  const bytes = await crypto.subtle.digest("SHA-256",new TextEncoder().encode(value));
  return Array.from(new Uint8Array(bytes), x => x.toString(16).padStart(2,"0")).join("");
}
async function db(path:string,method:string,body?:unknown) {
  const response = await fetch(base+path,{method,headers:{ apikey:service, Authorization:"Bearer "+service,
    Prefer:"return=representation","Content-Type":"application/json" },
    body:body ? JSON.stringify(body):undefined,signal:AbortSignal.timeout(8000)});
  if (!response.ok) throw Error("database");
  return response.json();
}
function publicUrl(input:unknown) {
  if(typeof input!=="string" || input.length>3500) return "";
  try {
    const url=new URL(input);
    const host=url.hostname.replace(/\.$/,"");
    if(url.protocol!=="https:" || url.port || url.username || url.password ||
        !/^[a-z0-9.-]+\.[a-z]{2,}$/.test(host) || /\.(local|internal|localhost|lan|home)$/.test(host) ||
        [...url.searchParams.keys()].some(k=>/^(token|access_token|auth|password|signature|x-amz-signature|key|api_key)$/i.test(k))) return "";
    url.hash="";
    return url.href;
  } catch { return ""; }
}
Deno.serve(async req=>{
  if(req.method==="OPTIONS") return new Response(null,{headers});
  if(req.headers.has("origin") && req.headers.get("origin")!==origin) return error("Origen no admitido",403);
  const id=new URL(req.url).searchParams.get("e") || "";
  const owner=req.headers.get("x-link-owner") || "";
  const table="podcast_episode_links";
  try {
    if(req.method!=="GET" && !/^[A-Za-z0-9-]{26,64}$/.test(owner)) return error("Falta la clave de gestión",403);
    if(req.method==="POST") {
      const length=Number(req.headers.get("content-length"));
      if(!length || length>12000) return error("Datos demasiado grandes",413);
      const data=await req.json().catch(()=>null);
      const audio=publicUrl(data?.audio);
      if(!audio || typeof data?.title!=="string" || !data.title.trim()) return error("Comparte solo episodios públicos con audio HTTPS.");
      const duration=Number.isSafeInteger(data.duration) && data.duration>0 ? data.duration:0;
      if(!Number.isSafeInteger(data.start) || data.start<0 || data.start>359999 ||
        (duration && data.start>=duration)) return error("Elige un momento anterior al final.");
      const ip=req.headers.get("x-forwarded-for")?.split(",")[0].trim() || "unknown";
      if(!await db("rpc/podcast_watch_pair_allowed","POST",{p_fingerprint:await digest(service+":share:"+ip)}))
        return error("Espera unos minutos antes de crear más enlaces.",429);
      const episode={audio,title:data.title.trim().slice(0,300),podcast:String(data.podcast||"").slice(0,300),
        artwork:publicUrl(data.artwork),start:data.start,duration};
      const [row]=await db(table+"?select=id","POST",{owner_hash:await digest(owner),episode});
      return reply({id:row.id.replaceAll("-","")},201);
    }
    if(!/^[a-f0-9]{32}$/.test(id)) return error("Enlace no válido.");
    const path=table+"?id=eq."+id;
    if(req.method==="GET") {
      const [row]=await db(path+"&select=episode","GET");
      return row ? reply(row.episode) : error("Este enlace ya no está disponible.",404);
    }
    if(req.method==="DELETE") {
      const [row]=await db(path+"&owner_hash=eq."+await digest(owner)+"&select=id","DELETE");
      return row ? reply({removed:true}) : error("No se encontró el enlace.",404);
    }
    return error("Método no admitido",405);
  } catch { return error("No se ha podido abrir el enlace. Inténtalo de nuevo.",503); }
});
