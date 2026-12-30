// Pedometer bug-report relay (v0.1.71). One tap in the app posts ONE
// integrated report here; no share sheet, no recipient in the app.
// The destination address lives only as the BUG_EMAIL_TO worker
// secret. Email goes out via Resend when RESEND_API_KEY is set;
// until then reports are stored in KV (90 days) and the response
// honestly says emailed:false — delivery is never faked.
// Guards: 64 KB cap, 5 reports/day per IP (hashed), JSON only.
const MAX_BYTES = 65536;
const MAX_PER_DAY = 5;

async function sha256Hex(text) {
  const d = await crypto.subtle.digest("SHA-256",
    new TextEncoder().encode(text));
  return [...new Uint8Array(d)]
    .map(b => b.toString(16).padStart(2, "0")).join("");
}

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    if (req.method === "GET" && url.pathname === "/")
      return Response.json({ok: true, service: "pedometer-bug"});
    if (req.method !== "POST" || url.pathname !== "/report")
      return Response.json({ok: false, error: "not found"},
        {status: 404});
    const len = Number(req.headers.get("content-length") || 0);
    if (len > MAX_BYTES)
      return Response.json({ok: false, error: "too large"},
        {status: 413});
    let body;
    try { body = await req.json(); }
    catch { return Response.json({ok: false, error: "bad json"},
      {status: 400}); }
    const report = String(body.report || "");
    const version = String(body.version || "").slice(0, 32);
    if (!report || report.length > MAX_BYTES)
      return Response.json({ok: false, error: "bad report"},
        {status: 400});

    const ip = req.headers.get("cf-connecting-ip") || "unknown";
    const day = new Date().toISOString().slice(0, 10);
    const rlKey = "rl:" + (await sha256Hex(ip)).slice(0, 24) + ":" + day;
    const used = Number(await env.BUGS.get(rlKey) || 0);
    if (used >= MAX_PER_DAY)
      return Response.json({ok: false, error: "rate limited"},
        {status: 429});
    await env.BUGS.put(rlKey, String(used + 1),
      {expirationTtl: 90000});

    const id = Date.now().toString(36) + "-"
      + crypto.randomUUID().slice(0, 8);
    await env.BUGS.put("rep:" + id,
      JSON.stringify({version, at: new Date().toISOString(), report}),
      {expirationTtl: 90 * 86400});

    let emailed = false;
    if (env.RESEND_API_KEY && env.BUG_EMAIL_TO) {
      try {
        const r = await fetch("https://api.resend.com/emails", {
          method: "POST",
          headers: {
            "Authorization": "Bearer " + env.RESEND_API_KEY,
            "Content-Type": "application/json"},
          body: JSON.stringify({
            from: env.BUG_EMAIL_FROM || "onboarding@resend.dev",
            to: [env.BUG_EMAIL_TO],
            subject: "گزارش خطای قدم‌شمار " + version,
            text: report})});
        emailed = r.ok;
      } catch { emailed = false; }
    }
    return Response.json({ok: true, stored: true, emailed, id});
  }
};
