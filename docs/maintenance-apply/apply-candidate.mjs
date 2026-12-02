function plan(input,env,now,target){
 const deny=(status,reason)=>({status,reason});
 if(input.method!=="POST"||input.path!=="/apply"||!input.header)return deny(404,"route");
 if(env.VOID_MAINTENANCE_APPLY_ENABLED!=="true")return deny(503,"disabled");
 if(env.NEON_BRANCH_ID!=="br-crimson-resonance-biipjrjf"||!/^trigger-[a-zA-Z0-9-]{1,100}$/.test(env.VOID_APPLY_TRIGGER_ID||""))return deny(503,"configuration");
 const e=input.event;
 if(e?.version!==1||e.invocation_id!==input.header||e.trigger?.type!=="schedule"||e.trigger.id!==env.VOID_APPLY_TRIGGER_ID||e.trigger.name!=="void-guardian-stage-maintenance-apply")return deny(403,"event");
 const stamp=e.data?.scheduled_at;
 if(typeof stamp!=="string"||!/^\d{4}-\d{2}-\d{2}T03:00:00(?:\.0{1,6})?Z$/.test(stamp))return deny(403,"occurrence");
 const ms=Date.parse(stamp);
 if(!Number.isFinite(ms)||new Date(ms).toISOString().slice(0,19)!==stamp.slice(0,19))return deny(403,"occurrence");
 if(ms>now)return deny(503,"future");
 if(now-ms>1800000)return deny(204,"stale");
 if(!target||target.protocol!=="postgresql:"||target.hostname!=="ep-delicate-forest-bikvzdcm.c-5.ap-southeast-1.aws.neon.tech"||target.port&&target.port!=="5432"||target.username!=="guardian_v2_stage_apply"||!target.hasPassword||target.pathname!=="/void_guardian_v2_stage"||target.hash||target.sslmode!=="require"||target.queryKeys.length!==1||target.queryKeys[0]!=="sslmode")return deny(503,"configuration");
 return {status:200,reason:"ready",occurrence:new Date(ms).toISOString()};
}
function parseResult(body){
 const rows=body?.results?.[2]?.rows;
 if(!Array.isArray(rows)||rows.length!==1||!Array.isArray(rows[0])||rows[0].length!==1||typeof rows[0][0]!=="string")throw Error("result shape");
 const value=JSON.parse(rows[0][0]);
 const isCounts=x=>x&&x.mode==="apply"&&Object.keys(x).length===5&&["unused_single","unused_collective","consumed_single","consumed_collective"].every(k=>Number.isInteger(x[k])&&x[k]>=0&&x[k]<=10);
 if(isCounts(value))return value;
 if(value?.mode==="duplicate"&&Object.keys(value).length===2&&isCounts(value.original))return value;
 throw Error("result shape");
}
async function apply(request,env=process.env,http=fetch,log=console,clock=Date.now){
 try{
 const method=request.method,path=new URL(request.url).pathname,header=request.headers.get("X-Neon-Trigger-Invocation-Id");
 if(method!=="POST"||path!=="/apply"||!header)return new Response(null,{status:404});
 if(env.VOID_MAINTENANCE_APPLY_ENABLED!=="true")return new Response(null,{status:503});
 let event;
 try{event=await request.json()}catch{return new Response(null,{status:403})}
 const connection=env.VOID_APPLY_DATABASE_URL;
 let target=null;
 try{const u=new URL(connection);target={protocol:u.protocol,hostname:u.hostname,port:u.port,username:decodeURIComponent(u.username),hasPassword:!!u.password,pathname:u.pathname,hash:u.hash,sslmode:u.searchParams.get("sslmode"),queryKeys:[...u.searchParams.keys()]}}catch{}
 const decision=plan({method,path,header,event},env,clock(),target);
 if(decision.status!==200){
  if(decision.reason==="stale")log.info("guardian_maintenance_apply_stale_skipped");
  return new Response(null,{status:decision.status});
 }
 const response=await http("https://"+target.hostname+"/sql",{method:"POST",redirect:"error",signal:AbortSignal.timeout(30000),headers:{"Content-Type":"application/json","Neon-Connection-String":connection,"Neon-Raw-Text-Output":"true","Neon-Array-Mode":"true","Neon-Batch-Read-Only":"false"},body:JSON.stringify({queries:[{query:"SET LOCAL lock_timeout = '5s'",params:[]},{query:"SET LOCAL statement_timeout = '20s'",params:[]},{query:"SELECT guardian_maintenance_apply.run_daily($1::timestamptz) AS result",params:[decision.occurrence]}]})});
 if(!response.ok)throw Error("database response");
 const value=parseResult(await response.json());
 log.info(JSON.stringify({event:"guardian_maintenance_apply",...value}));
 return new Response(null,{status:204});
 }catch{
 log.error("guardian_maintenance_apply_failed");
 return new Response(null,{status:503});
 }
}
export {plan,parseResult,apply};
export default {fetch:apply};
