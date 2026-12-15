const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type, prefer, range, accept-profile, content-profile, cache-control, x-upsert, x-file-size, x-metadata, content-range, x-swd-client-platform, x-swd-app-id, x-swd-app-version-code, x-swd-app-version-name",
  "Access-Control-Allow-Methods": "GET, POST, PUT, PATCH, DELETE, OPTIONS, HEAD",
  "Access-Control-Max-Age": "86400",
};

export const MIN_ANDROID_VERSION_CODE = 13;
export const ANDROID_PACKAGE = "com.swd.callerid";

export function clientDecision(headers: Headers): { allowed: boolean; status: number; code: string; message: string } {
  const platform = (headers.get("x-swd-client-platform") || "").toLowerCase();
  if (platform !== "android" && platform !== "web") {
    return { allowed: false, status: 400, code: "SWD_CLIENT_PLATFORM_REQUIRED", message: "Client platform is missing." };
  }
  if (platform === "web") {
    return { allowed: true, status: 200, code: "OK", message: "Web client accepted." };
  }
  const packageName = headers.get("x-swd-app-id") || "";
  const versionCode = Number(headers.get("x-swd-app-version-code") || "0");
  if (packageName !== ANDROID_PACKAGE) {
    return { allowed: false, status: 403, code: "SWD_APP_NOT_RECOGNIZED", message: "This Android app is not recognized." };
  }
  if (!Number.isSafeInteger(versionCode) || versionCode < MIN_ANDROID_VERSION_CODE) {
    return { allowed: false, status: 426, code: "SWD_APP_UPDATE_REQUIRED", message: "Cusboonaysii SOM WATER APP si aad u sii wadato.", };
  }
  return { allowed: true, status: 200, code: "OK", message: "Android version accepted." };
}

export function upstreamPath(pathname: string): string | null {
  // Supabase Edge Runtime versions may expose either the full external path
  // (/functions/v1/<name>/...) or the function-relative path (/<name>/...).
  // Accept both forms so nested Auth/REST/Storage routes do not return 404.
  const markers = ["/functions/v1/swd-version-gateway/", "/swd-version-gateway/"];
  let path: string | null = null;
  for (const marker of markers) {
    const at = pathname.lastIndexOf(marker);
    if (at >= 0) {
      path = pathname.slice(at + marker.length);
      break;
    }
  }
  if (!path) return null;
  if (!/^(auth\/v1|rest\/v1|storage\/v1|functions\/v1)\//.test(path)) return null;
  if (path.startsWith("functions/v1/") && path !== "functions/v1/clever-processor") return null;
  return path;
}

export function readPublishableKey(raw: string | undefined): string | undefined {
  try {
    const keys = JSON.parse(raw || "{}");
    return typeof keys.default === "string" && keys.default.startsWith("sb_publishable_") ? keys.default : undefined;
  } catch {
    return undefined;
  }
}

function jsonResponse(status: number, body: Record<string, unknown>): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" },
  });
}

export async function handleRequest(request: Request): Promise<Response> {
  if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: corsHeaders });
  const decision = clientDecision(request.headers);
  if (!decision.allowed) {
    return jsonResponse(decision.status, {
      ok: false,
      code: decision.code,
      error: decision.message,
      minimum_version_code: MIN_ANDROID_VERSION_CODE,
      required_version: "1.9.3",
      update_required: decision.code === "SWD_APP_UPDATE_REQUIRED",
    });
  }

  const path = upstreamPath(new URL(request.url).pathname);
  if (!path) return jsonResponse(404, { ok: false, code: "SWD_ROUTE_NOT_ALLOWED", error: "Requested API route is not available through this gateway." });

  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  const publishableKey = readPublishableKey(Deno.env.get("APP_PUBLISHABLE_KEYS"));
  if (!supabaseUrl || !publishableKey) return jsonResponse(503, { ok: false, code: "SWD_GATEWAY_NOT_CONFIGURED", error: "Gateway publishable-key configuration is incomplete." });

  const upstreamHeaders = new Headers();
  for (const name of ["authorization", "content-type", "accept", "prefer", "range", "accept-profile", "content-profile", "cache-control", "x-upsert", "x-file-size", "x-metadata", "content-range", "x-client-info"]) {
    const value = request.headers.get(name);
    if (value) upstreamHeaders.set(name, value);
  }
  upstreamHeaders.set("apikey", publishableKey);

  const target = supabaseUrl.replace(/\/$/, "") + "/" + path + new URL(request.url).search;
  const method = request.method.toUpperCase();
  const body = method === "GET" || method === "HEAD" ? undefined : await request.arrayBuffer();
  try {
    const upstream = await fetch(target, { method, headers: upstreamHeaders, body, redirect: "manual" });
    const responseHeaders = new Headers();
    for (const name of ["content-type", "content-range", "range", "etag", "last-modified", "cache-control", "preference-applied", "content-length", "x-total-count"]) {
      const value = upstream.headers.get(name);
      if (value) responseHeaders.set(name, value);
    }
    for (const [name, value] of Object.entries(corsHeaders)) responseHeaders.set(name, value);
    responseHeaders.set("Cache-Control", "no-store");
    return new Response(upstream.body, { status: upstream.status, headers: responseHeaders });
  } catch (_error) {
    return jsonResponse(502, { ok: false, code: "SWD_UPSTREAM_UNAVAILABLE", error: "Supabase service is temporarily unavailable." });
  }
}

if (import.meta.main) Deno.serve(handleRequest);
