export async function cloudinarySignature(params: Record<string, string>, secret: string): Promise<string> {
  const canonical = Object.keys(params).sort().map((key) => `${key}=${params[key]}`).join("&") + secret;
  const digest = await crypto.subtle.digest("SHA-1", new TextEncoder().encode(canonical));
  return [...new Uint8Array(digest)].map((byte) => byte.toString(16).padStart(2, "0")).join("");
}

export function validateMediaInput(resource: unknown, mimeType: unknown, size: unknown): { resource: "image" | "video"; mimeType: string; size: number } | null {
  if (resource !== "image" && resource !== "video") return null;
  const normalizedMime = String(mimeType || "").toLowerCase();
  const parsedSize = Number(size);
  const maxSize = resource === "video" ? 100 * 1024 * 1024 : 15 * 1024 * 1024;
  if (!Number.isSafeInteger(parsedSize) || parsedSize <= 0 || parsedSize > maxSize) return null;
  const allowedMime = resource === "image"
    ? /^image\/(jpeg|png|webp|gif|avif)$/
    : /^video\/(mp4|webm|quicktime)$/;
  if (!allowedMime.test(normalizedMime)) return null;
  return { resource, mimeType: normalizedMime, size: parsedSize };
}
