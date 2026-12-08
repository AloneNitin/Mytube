import { importX509, jwtVerify, decodeProtectedHeader } from "jose";
import { cloudinarySignature, validateMediaInput } from "./cloudinary";

interface Env {
  FIREBASE_PROJECT_ID: string;
  CLOUDINARY_CLOUD_NAME: string;
  CLOUDINARY_API_KEY: string;
  CLOUDINARY_API_SECRET: string;
  ALLOWED_ORIGINS: string;
}

type AuthUser = { uid: string };

let certCache: { certs: Record<string, string>; expiresAt: number } | null = null;

function json(data: unknown, status = 200, headers: HeadersInit = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", ...headers },
  });
}

function allowedOrigin(request: Request, env: Env): string | null {
  const origin = request.headers.get("Origin");
  if (!origin) return null;
  const allowlist = env.ALLOWED_ORIGINS.split(",").map((x) => x.trim()).filter(Boolean);
  return allowlist.includes(origin) ? origin : null;
}

function corsHeaders(origin: string | null): HeadersInit {
  if (!origin) return {};
  return {
    "access-control-allow-origin": origin,
    "access-control-allow-methods": "POST, OPTIONS, GET",
    "access-control-allow-headers": "Authorization, Content-Type",
    "access-control-max-age": "600",
    "vary": "Origin",
  };
}

async function firebaseCerts() {
  if (certCache && certCache.expiresAt > Date.now()) return certCache.certs;
  const response = await fetch("https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com");
  if (!response.ok) throw new Error("Firebase signing keys unavailable");
  const certs = await response.json<Record<string, string>>();
  const cacheControl = response.headers.get("cache-control") || "";
  const match = cacheControl.match(/max-age=(\d+)/i);
  const maxAge = Math.min(Number(match?.[1] || 300), 3600);
  certCache = { certs, expiresAt: Date.now() + maxAge * 1000 };
  return certs;
}

async function authenticate(request: Request, env: Env): Promise<AuthUser> {
  const authorization = request.headers.get("Authorization") || "";
  const token = authorization.startsWith("Bearer ") ? authorization.slice(7) : "";
  if (!token || token.length > 8192) throw new Error("UNAUTHENTICATED");
  const header = decodeProtectedHeader(token);
  if (header.alg !== "RS256" || typeof header.kid !== "string") throw new Error("UNAUTHENTICATED");
  const certs = await firebaseCerts();
  const cert = certs[header.kid];
  if (!cert) throw new Error("UNAUTHENTICATED");
  const key = await importX509(cert, "RS256");
  const { payload } = await jwtVerify(token, key, {
    algorithms: ["RS256"],
    issuer: `https://securetoken.google.com/${env.FIREBASE_PROJECT_ID}`,
    audience: env.FIREBASE_PROJECT_ID,
    clockTolerance: 5,
  });
  if (typeof payload.sub !== "string" || !payload.sub || payload.sub.length > 128) throw new Error("UNAUTHENTICATED");
  const now = Math.floor(Date.now() / 1000);
  if (typeof payload.iat !== "number" || payload.iat > now + 5 || typeof payload.auth_time !== "number" || payload.auth_time > now + 5) throw new Error("UNAUTHENTICATED");
  return { uid: payload.sub };
}

async function readSmallJson<T>(request: Request, maxBytes: number): Promise<T> {
  const contentType = request.headers.get("content-type") || "";
  if (!contentType.toLowerCase().startsWith("application/json")) throw new Error("BAD_REQUEST");
  const declaredLength = request.headers.get("content-length");
  if (declaredLength !== null) {
    const length = Number(declaredLength);
    if (!Number.isSafeInteger(length) || length < 0) throw new Error("BAD_REQUEST");
    if (length > maxBytes) throw new Error("TOO_LARGE");
  }
  if (!request.body) throw new Error("BAD_REQUEST");
  const reader = request.body.getReader();
  const chunks: Uint8Array[] = [];
  let total = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > maxBytes) { await reader.cancel(); throw new Error("TOO_LARGE"); }
      chunks.push(value);
    }
  } finally { reader.releaseLock(); }
  const bytes = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.byteLength; }
  try { return JSON.parse(new TextDecoder("utf-8", { fatal: true, ignoreBOM: false }).decode(bytes)) as T; }
  catch { throw new Error("BAD_REQUEST"); }
}

function validateEnv(env: Env) {
  for (const key of ["FIREBASE_PROJECT_ID", "CLOUDINARY_CLOUD_NAME", "CLOUDINARY_API_KEY", "CLOUDINARY_API_SECRET", "ALLOWED_ORIGINS"] as const) {
    if (!env[key]) throw new Error(`Missing server configuration: ${key}`);
  }
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    let origin: string | null = null;
    try {
      validateEnv(env);
      origin = allowedOrigin(request, env);
      if (request.method === "OPTIONS") {
        if (!origin) return new Response(null, { status: 403 });
        return new Response(null, { status: 204, headers: corsHeaders(origin) });
      }
      if (request.headers.has("Origin") && !origin) return json({ error: "Origin not allowed" }, 403);

      if (url.pathname === "/health" && request.method === "GET") {
        return json({ status: "ok", service: "klyro-gateway", mediaDelivery: "not-enabled" }, 200, corsHeaders(origin));
      }

      if (url.pathname === "/v1/media/upload-signature" && request.method === "POST") {
        const user = await authenticate(request, env);
        const body = await readSmallJson<{ resource?: string; mimeType?: string; size?: number }>(request, 4096);
        const input = validateMediaInput(body.resource, body.mimeType, body.size);
        if (!input) return json({ error: "Unsupported media type or size" }, 400, corsHeaders(origin));
        const { resource } = input;

        const timestamp = Math.floor(Date.now() / 1000).toString();
        const folder = `klyro-private/${user.uid}`;
        const publicId = crypto.randomUUID();
        const params = { folder, overwrite: "false", public_id: publicId, timestamp, type: "authenticated" };
        const signature = await cloudinarySignature(params, env.CLOUDINARY_API_SECRET);
        return json({
          cloudName: env.CLOUDINARY_CLOUD_NAME,
          apiKey: env.CLOUDINARY_API_KEY,
          resource,
          uploadUrl: `https://api.cloudinary.com/v1_1/${env.CLOUDINARY_CLOUD_NAME}/${resource}/upload`,
          fields: { ...params, signature },
          asset: { folder, publicId, resourceType: resource, deliveryType: "authenticated" },
          note: "Client-reported size is a preflight only; enforce hard size and format limits in the Cloudinary upload preset as well.",
        }, 200, corsHeaders(origin));
      }

      if (url.pathname === "/v1/media/delivery-url" && request.method === "POST") {
        return json({ error: "Private delivery is disabled until server-side Firestore audience checks are implemented." }, 501, corsHeaders(origin));
      }

      return json({ error: "Not found" }, 404, corsHeaders(origin));
    } catch (error) {
      const message = error instanceof Error ? error.message : "";
      if (message === "UNAUTHENTICATED") return json({ error: "Authentication required" }, 401, corsHeaders(origin));
      if (message === "TOO_LARGE") return json({ error: "Request too large" }, 413, corsHeaders(origin));
      if (message === "BAD_REQUEST") return json({ error: "Invalid JSON request" }, 400, corsHeaders(origin));
      // Never return secrets, raw tokens, or provider error payloads.
      return json({ error: "Gateway request failed" }, 500, corsHeaders(origin));
    }
  },
};
