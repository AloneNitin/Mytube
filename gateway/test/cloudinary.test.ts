import { describe, expect, it } from "vitest";
import { cloudinarySignature, validateMediaInput } from "../src/cloudinary";

describe("Cloudinary signature", () => {
  it("sorts parameter keys before generating the signature", async () => {
    const a = await cloudinarySignature({ timestamp: "1700000000", folder: "klyro-private/u1" }, "test-secret");
    const b = await cloudinarySignature({ folder: "klyro-private/u1", timestamp: "1700000000" }, "test-secret");
    expect(a).toBe(b);
    expect(a).toMatch(/^[a-f0-9]{40}$/);
  });

  it("changes when a signed parameter changes", async () => {
    const a = await cloudinarySignature({ timestamp: "1700000000" }, "test-secret");
    const b = await cloudinarySignature({ timestamp: "1700000001" }, "test-secret");
    expect(a).not.toBe(b);
  });
});

describe("media upload preflight", () => {
  it("accepts supported image and video types within declared limits", () => {
    expect(validateMediaInput("image", "image/webp", 1024)?.resource).toBe("image");
    expect(validateMediaInput("video", "video/mp4", 1024)?.resource).toBe("video");
  });

  it("rejects unsupported types, zero sizes and oversize declarations", () => {
    expect(validateMediaInput("image", "image/svg+xml", 100)).toBeNull();
    expect(validateMediaInput("video", "video/mp4", 100 * 1024 * 1024 + 1)).toBeNull();
    expect(validateMediaInput("image", "image/png", 0)).toBeNull();
  });
});
