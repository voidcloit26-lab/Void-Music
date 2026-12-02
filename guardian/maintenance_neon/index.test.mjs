import test from "node:test";
import assert from "node:assert/strict";
import {preview} from "./index.mjs";
const env={NEON_BRANCH_ID:"br-crimson-resonance-biipjrjf",DATABASE_URL:"postgresql://guardian_v2_stage_preview:fake@example.neon.tech/void_guardian_v2_stage?sslmode=require"};
const event={version:1,invocation_id:"test",trigger:{type:"schedule",name:"void-guardian-stage-maintenance-preview"}};
const req=(body=event,header=true)=>new Request("https://example.com/preview",{method:"POST",headers:header?{"X-Neon-Trigger-Invocation-Id":"test"}:{},body:JSON.stringify(body)});
const quiet={info(){},error(){}};
test("requires a Neon trigger header and matching event",async()=>{
  const deny=()=>{throw new Error("unexpected network");};
  assert.equal((await preview(req(event,false),env,deny,quiet)).status,404);
  assert.equal((await preview(req({...event,invocation_id:"wrong"}),env,deny,quiet)).status,403);
  assert.equal((await preview(req(),{...env,NEON_BRANCH_ID:"wrong"},deny,quiet)).status,503);
});
test("requests only the fixed aggregate interface in a read-only transaction",async()=>{
  const counts={mode:"preview",unused_single:1,unused_collective:0,consumed_single:0,consumed_collective:0};
  let called=0;
  const response=await preview(req(),env,async(url,options)=>{
    called++;
    assert.equal(url,"https://example.neon.tech/sql");
    assert.equal(options.redirect,"error");
    assert.equal(options.headers["Neon-Batch-Read-Only"],"true");
    assert.deepEqual(JSON.parse(options.body).queries.map(q=>q.query),["SET LOCAL lock_timeout = '5s'","SET LOCAL statement_timeout = '20s'","SELECT guardian_maintenance_preview.counts() AS counts"]);
    return Response.json({results:[{},{},{rows:[[JSON.stringify(counts)]]}]});
  },quiet);
  assert.equal(response.status,204);
  assert.equal(called,1);
});
test("rejects privileged credentials or a non-preview database result",async()=>{
  const deny=()=>{throw new Error("unexpected network");};
  assert.equal((await preview(req(),{...env,DATABASE_URL:env.DATABASE_URL.replace("guardian_v2_stage_preview","guardian_v2_stage_owner")},deny,quiet)).status,503);
  assert.equal((await preview(req(),env,async()=>Response.json({results:[{},{},{rows:[['{"mode":"apply"}']]}]}),quiet)).status,503);
});

test("rejects wrong method, route, trigger type and name without contacting the database", async () => {
  let calls=0;
  const deny=()=>{calls++;throw new Error("unexpected network");};
  for(const request of [new Request("https://example.com/preview"),new Request("https://example.com/other",{method:"POST",headers:{"X-Neon-Trigger-Invocation-Id":"test"},body:JSON.stringify(event)}),req({...event,trigger:{...event.trigger,type:"storage_object_created"}}),req({...event,trigger:{...event.trigger,name:"other"}})]){
    assert.ok([403,404].includes((await preview(request,env,deny,quiet)).status));
  }
  assert.equal(calls,0);
});
test("rejects invalid database targets before sending credentials", async () => {
  let calls=0;
  const deny=()=>{calls++;throw new Error("unexpected network");};
  for(const url of [env.DATABASE_URL.replace("example.neon.tech","example.neon.tech.evil.invalid"),env.DATABASE_URL.replace("void_guardian_v2_stage?","other?"),env.DATABASE_URL.replace("sslmode=require","sslmode=disable"),env.DATABASE_URL.replace(":fake@","@"),"not-a-url"]){
    assert.equal((await preview(req(),{...env,DATABASE_URL:url},deny,quiet)).status,503);
  }
  assert.equal(calls,0);
});
test("database and transport failures return retryable status without leaking errors", async () => {
  const logs=[];
  const log={info:(s)=>logs.push(s),error:(s)=>logs.push(s)};
  for(const failure of [async()=>{throw new Error(env.DATABASE_URL)},async()=>new Response(env.DATABASE_URL,{status:500}),async()=>new Response("invalid JSON")]){
    assert.equal((await preview(req(),env,failure,log)).status,503);
  }
  assert.deepEqual(logs,Array(3).fill("guardian_maintenance_preview_failed"));
});
test("malformed, extra and out-of-range counts fail closed", async () => {
  const valid={mode:"preview",unused_single:0,unused_collective:0,consumed_single:0,consumed_collective:0};
  for(const invalid of [{...valid,unused_single:-1},{...valid,unused_single:1001},{...valid,unused_single:"1"},{...valid,unused_single:0.5},{...valid,unexpected:1},{...valid,mode:"apply"},null]){
    const response=await preview(req(),env,async()=>Response.json({results:[{},{},{rows:[[JSON.stringify(invalid)]]}]}),quiet);
    assert.equal(response.status,503);
  }
});
test("repeated scheduled delivery never requests a mutation", async () => {
  const batches=[];
  const mock=async(_url,options)=>{
    batches.push(JSON.parse(options.body));
    assert.equal(options.headers["Neon-Batch-Read-Only"],"true");
    return Response.json({results:[{},{},{rows:[[JSON.stringify({mode:"preview",unused_single:0,unused_collective:0,consumed_single:0,consumed_collective:0})]]}]});
  };
  for(let i=0;i<3;i++) assert.equal((await preview(req(),env,mock,quiet)).status,204);
  assert.equal(batches.length,3);
  assert.deepEqual(batches[0],batches[1]);
  assert.deepEqual(batches[1],batches[2]);
  assert.equal(batches[0].queries[2].query,"SELECT guardian_maintenance_preview.counts() AS counts");
});
