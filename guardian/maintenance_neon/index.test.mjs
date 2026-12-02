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
