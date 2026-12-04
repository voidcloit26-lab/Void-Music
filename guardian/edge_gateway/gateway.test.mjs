import test from "node:test";
import assert from "node:assert/strict";
import worker,{handle,route} from "./gateway.mjs";
const good={limit:async()=>({success:true})};
const env={VOID_SERVICE:"account",VOID_GATEWAY_SECRET:"a".repeat(64),API_LIMIT:good,HEALTH_LIMIT:good,DOWNLOAD_LIMIT:good};
const req=(path,init={})=>new Request("https://api.example.com"+path,{...init,headers:{"CF-Connecting-IP":"192.0.2.1",...init.headers}});
test("role separation and exact routes",()=>{
  assert.equal(route("account","/owner/v2/summary","POST"),null);
  assert.equal(route("business","/owner/v2/mfa/unlock","POST"),"api");
  assert.equal(route("business","/owner/v2/price","POST"),null);
  assert.equal(route("account","/v2/releases/1/apk","GET"),"download");
  assert.equal(route("account","/v2/releases/01/apk","GET"),null);
});
test("overwrites injected secret and only forwards approved headers",async()=>{
  const res=await handle(req("/v2/execute",{method:"POST",body:"{}",headers:{"Content-Type":"application/json","X-VOID-Gateway":"bad","X-Forwarded-For":"bad","Authorization":"Bearer a.b.c"}}),env,async(url,opts)=>{
    assert.equal(url,"https://void-guardian-v2-prod-account-wrii.onrender.com/v2/execute");
    assert.equal(opts.headers.get("X-VOID-Gateway"),env.VOID_GATEWAY_SECRET);
    assert.equal(opts.headers.get("Authorization"),"Bearer a.b.c");
    assert.equal(opts.headers.get("X-Forwarded-For"),null);
    assert.equal(opts.redirect,"manual");
    return new Response("{}",{headers:{"Set-Cookie":"secret","Content-Type":"application/json"}});
  });
  assert.equal(res.status,200);assert.equal(res.headers.get("Set-Cookie"),null);
});
test("rate limit and binding failure do not reach origin",async()=>{
  let calls=0;const origin=async()=>{calls++;return new Response("{}");};
  assert.equal((await handle(req("/edgez"),{...env,HEALTH_LIMIT:{limit:async()=>({success:false})}},origin)).status,429);
  assert.equal((await handle(req("/edgez"),{...env,HEALTH_LIMIT:null},origin)).status,503);
  assert.equal(calls,0);
});
test("reject unknown paths browser requests queries and missing source IP",async()=>{
  const origin=async()=>{throw Error("must not fetch")};
  for(const r of [req("/unknown"),req("/edgez?x=1"),req("/edgez",{headers:{Origin:"https://example.com"}}),new Request("https://api.example.com/edgez")])
    assert.ok([403,404].includes((await handle(r,env,origin)).status));
});
test("oversized body never reaches origin",async()=>{
  const r=req("/v2/execute",{method:"POST",headers:{"Content-Type":"application/json"},body:"x".repeat(618497)});
  assert.equal((await handle(r,env,async()=>{throw Error("must not fetch")})).status,413);
});
test("redirect never forwarded",async()=>{
  assert.equal((await handle(req("/edgez"),env,async()=>new Response(null,{status:302,headers:{Location:"https://example.com"}}))).status,503);
});

test("platform execution context is not mistaken for upstream fetch",async(t)=>{
  t.mock.method(globalThis,"fetch",async()=>new Response("{}",{status:200}));
  const result=await worker.fetch(req("/edgez"),env,{waitUntil(){}});
  assert.equal(result.status,200);
});
