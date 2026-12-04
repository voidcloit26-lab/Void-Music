// Dedicated API gateway, never a website or open proxy.
// No customer JWT or gateway secret is logged, cached or returned.
const origins = {
  account: "https://void-guardian-v2-prod-account-wrii.onrender.com",
  business: "https://void-guardian-v2-prod-business-wrii.onrender.com",
};
const ownerPaths = new Set(["summary","member","state","audit","codes/create","codes/list","codes/cancel","codes/cancel_many","codes/history","mfa/unlock","mfa/lock"]);
function reply(status, error) {
  const headers = {"Content-Type":"application/json","Cache-Control":"no-store","X-Content-Type-Options":"nosniff"};
  if (status === 429) headers["Retry-After"] = "60";
  return new Response(JSON.stringify({error}),{status,headers});
}
export function route(service,path,method) {
  if ((path === "/healthz" || path === "/edgez") && method === "GET") return "health";
  if (service === "account") {
    if (method === "POST" && (path === "/v2/challenge" || path === "/v2/execute")) return "api";
    if (method === "GET" && /^\/v2\/releases\/[1-9][0-9]{0,18}\/apk$/.test(path)) return "download";
  } else if (service === "business" && method === "POST" && path.startsWith("/owner/v2/") && ownerPaths.has(path.slice(10))) return "api";
  return null;
}
async function boundedBody(request, max) {
  if (!request.body) return null;
  const reader=request.body.getReader();
  let total=0; const chunks=[];
  try {
    for (;;) {
      const {done,value}=await reader.read();
      if (done) break;
      total+=value.byteLength;
      if(total>max){await reader.cancel();return null;}
      chunks.push(value);
    }
  } finally {reader.releaseLock();}
  if (!total) return null;
  const body=new Uint8Array(total);let offset=0;
  for(const chunk of chunks){body.set(chunk,offset);offset+=chunk.byteLength;}
  return body;
}
export async function handle(request,env,upstream=fetch) {
  try {
    const service=env.VOID_SERVICE;
    if (!Object.hasOwn(origins,service) || !/^[a-f0-9]{64}$/.test(env.VOID_GATEWAY_SECRET||"")) return reply(503,"unavailable");
    const url=new URL(request.url);
    if(url.protocol!=="https:" || url.search || request.headers.has("Origin") || request.headers.has("Cookie")) return reply(404,"not_found");
    const kind=route(service,url.pathname,request.method);
    if(!kind)return reply(404,"not_found");
    // Pre-auth abuse protection only. Carrier NAT can share an IP; the origin
    // still enforces durable verified-account quotas and owner MFA budgets.
    const ip=request.headers.get("CF-Connecting-IP")||"";
    if(!/^[0-9a-fA-F:.]{3,64}$/.test(ip))return reply(403,"access_denied");
    const limiter=kind==="download"?env.DOWNLOAD_LIMIT:kind==="health"?env.HEALTH_LIMIT:env.API_LIMIT;
    const result=await limiter.limit({key:service+":"+ip});
    if(result?.success!==true)return reply(429,"retry_later");
    const headers=new Headers();
    for(const name of ["Authorization","Content-Type","X-VOID-Owner-Session","X-VOID-Release-Ticket"]){
      const value=request.headers.get(name);if(value!==null)headers.set(name,value);
    }
    if((headers.get("Authorization")||"").length>8199)return reply(400,"invalid_request");
    headers.set("X-VOID-Gateway",env.VOID_GATEWAY_SECRET);
    let body;
    if(request.method==="POST"){
      if((headers.get("Content-Type")||"").split(";")[0].trim().toLowerCase()!=="application/json")return reply(415,"invalid_request");
      body=await boundedBody(request,service==="business"?4096:618496);
      if(!body)return reply(413,"invalid_request");
    }
    const response=await upstream(origins[service]+url.pathname,{method:request.method,headers,body,redirect:"manual",cache:"no-store"});
    if(response.status>=300&&response.status<400)return reply(503,"unavailable");
    const out=new Headers();
    for(const name of ["Content-Type","Content-Disposition","Content-Length","Retry-After","X-Content-Type-Options"]){
      const value=response.headers.get(name);if(value!==null)out.set(name,value);
    }
    out.set("Cache-Control","no-store");
    // Do not buffer the APK at the gateway.
    return new Response(response.body,{status:response.status,headers:out});
  } catch {return reply(503,"unavailable");}
}
export default {fetch(request,env) {return handle(request,env);}};
