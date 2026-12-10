export default async function handler(req, res) {
  if (req.method !== "GET") {
    res.statusCode = 405;
    res.setHeader("Allow", "GET");
    res.setHeader("Content-Type", "application/json; charset=utf-8");
    res.end(JSON.stringify({ ok: false, error: "Method not allowed" }));
    return;
  }

  const reqUrl = new URL(req.url || "/api/auth/vercel/callback", "https://localhost");
  const deepLink = new URL("shellpilot://oauth/vercel");

  for (const param of ["code", "state", "error", "error_description"]) {
    const val = reqUrl.searchParams.get(param);
    if (val) {
      deepLink.searchParams.set(param, val);
    }
  }

  const redirectTarget = deepLink.toString();
  res.statusCode = 302;
  res.setHeader("Location", redirectTarget);
  res.setHeader("Cache-Control", "no-store");
  res.end();
}
