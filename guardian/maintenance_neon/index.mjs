// VOID Guardian staging maintenance: preview only. No mutation mode exists.
const BRANCH = "br-crimson-resonance-biipjrjf";
const ROLE = "guardian_v2_stage_preview";
const DB = "void_guardian_v2_stage";
const NAME = "void-guardian-stage-maintenance-preview";
const KEYS = ["unused_single","unused_collective","consumed_single","consumed_collective"];

export async function preview(request, env = process.env, http = fetch, log = console) {
  const invocation = request.headers.get("X-Neon-Trigger-Invocation-Id");
  if (request.method !== "POST" || new URL(request.url).pathname !== "/preview" || !invocation)
    return new Response(null, {status: 404});
  if (env.NEON_BRANCH_ID !== BRANCH) return new Response(null, {status: 503});
  try {
    const event = await request.json();
    if (event.version !== 1 || event.invocation_id !== invocation ||
        event.trigger?.type !== "schedule" || event.trigger?.name !== NAME)
      return new Response(null, {status: 403});
    const connection = env.DATABASE_URL;
    const url = new URL(connection);
    if (url.protocol !== "postgresql:" || decodeURIComponent(url.username) !== ROLE ||
        url.pathname !== "/" + DB || !url.hostname.endsWith(".neon.tech") ||
        !url.password || url.searchParams.get("sslmode") !== "require")
      throw new Error("configuration");
    const response = await http("https://" + url.hostname + "/sql", {
      method: "POST", redirect: "error", signal: AbortSignal.timeout(30000),
      headers: {
        "Content-Type": "application/json",
        "Neon-Connection-String": connection,
        "Neon-Raw-Text-Output": "true",
        "Neon-Array-Mode": "true",
        "Neon-Batch-Read-Only": "true"
      },
      body: JSON.stringify({queries: [
        {query:"SET LOCAL lock_timeout = '5s'",params:[]},
        {query:"SET LOCAL statement_timeout = '20s'",params:[]},
        {query:"SELECT guardian_maintenance_preview.counts() AS counts",params:[]}
      ]})
    });
    if (!response.ok) throw new Error("database response");
    const result = await response.json();
    const rows = result.results?.[2]?.rows;
    if (!Array.isArray(rows) || rows.length !== 1 || rows[0].length !== 1)
      throw new Error("unexpected result");
    const counts = JSON.parse(rows[0][0]);
    if (counts.mode !== "preview" || Object.keys(counts).length !== 5 ||
        !KEYS.every(k => Number.isInteger(counts[k]) && counts[k] >= 0 && counts[k] <= 1000))
      throw new Error("invalid counts");
    log.info(JSON.stringify({event:"guardian_maintenance_preview", ...counts}));
    return new Response(null, {status: 204});
  } catch {
    // Never log connection strings, raw database errors, request bodies or secrets.
    log.error("guardian_maintenance_preview_failed");
    return new Response(null, {status: 503});
  }
}
export default {fetch: preview};
