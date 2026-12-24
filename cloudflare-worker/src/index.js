/**
 * Exposure App - Ephemeral Subject & Hair Matte Worker
 *
 * Uses Cloudflare Images binding (`segment: "foreground"`) which runs BiRefNet
 * background removal on the Cloudflare Images Free plan (5,000 unique transforms/month).
 *
 * Privacy guarantee:
 * - No R2 bucket, KV namespace, D1 database, or Cache API persistence is used.
 * - The uploaded image stream flows strictly in-memory through `env.IMAGES.input(...)`
 *   and is discarded as soon as the PNG matte response completes.
 */

const MAX_UPLOAD_BYTES = 10 * 1024 * 1024; // 10 MB proxy cap

function jsonResponse(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
    },
  });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);

    if (request.method === "GET" && (url.pathname === "/health" || url.pathname === "/")) {
      return jsonResponse({
        ok: true,
        service: "exposure-lens-blur-worker",
        hasImagesBinding: Boolean(env.IMAGES),
      });
    }

    if (request.method !== "POST" || (url.pathname !== "/segment" && url.pathname !== "/")) {
      return jsonResponse({ error: "METHOD_OR_PATH_NOT_ALLOWED" }, 405);
    }

    if (!env.IMAGES) {
      return jsonResponse(
        { error: "MISSING_IMAGES_BINDING", message: "Configure [images] binding = IMAGES in wrangler.jsonc" },
        500
      );
    }

    const contentType = (request.headers.get("Content-Type") || "").toLowerCase();
    if (
      !contentType.startsWith("image/jpeg") &&
      !contentType.startsWith("image/png") &&
      !contentType.startsWith("image/webp")
    ) {
      return jsonResponse({ error: "UNSUPPORTED_MEDIA_TYPE" }, 415);
    }

    const contentLength = Number(request.headers.get("Content-Length") || "0");
    if (contentLength > MAX_UPLOAD_BYTES) {
      return jsonResponse({ error: "PAYLOAD_TOO_LARGE", maxBytes: MAX_UPLOAD_BYTES }, 413);
    }

    let imageBytes = null;
    try {
      imageBytes = await request.arrayBuffer();
      if (!imageBytes || imageBytes.byteLength === 0) {
        return jsonResponse({ error: "EMPTY_BODY" }, 400);
      }
      if (imageBytes.byteLength > MAX_UPLOAD_BYTES) {
        return jsonResponse({ error: "PAYLOAD_TOO_LARGE", maxBytes: MAX_UPLOAD_BYTES }, 413);
      }

      const processed = await env.IMAGES
        .input(imageBytes)
        .transform({ segment: "foreground" })
        .output({ format: "image/png" });

      const upstream = processed.response();
      if (!upstream.ok) {
        const errText = await upstream.text().catch(() => "");
        if (upstream.status === 429 || errText.includes("9422")) {
          return jsonResponse(
            {
              error: "FREE_LIMIT_REACHED",
              code: 9422,
              message: "Cloudflare Images free monthly transformations exhausted (9422).",
            },
            429
          );
        }
        return jsonResponse(
          { error: "TRANSFORM_FAILED", status: upstream.status, detail: errText.slice(0, 300) },
          502
        );
      }

      const headers = new Headers(upstream.headers);
      headers.set("Content-Type", "image/png");
      headers.set("Cache-Control", "no-store, no-cache, must-revalidate");
      headers.set("X-Exposure-Matte-Source", "cloudflare-birefnet");
      headers.set("X-Exposure-Retention", "none");

      return new Response(upstream.body, {
        status: 200,
        headers,
      });
    } catch (err) {
      const msg = String(err?.message || err || "");
      const code = Number(err?.code || 0);
      if (code === 9422 || msg.includes("9422") || msg.toLowerCase().includes("exhausted")) {
        return jsonResponse(
          {
            error: "FREE_LIMIT_REACHED",
            code: 9422,
            message: "Cloudflare Images free monthly transformations exhausted (9422).",
          },
          429
        );
      }
      return jsonResponse({ error: "WORKER_ERROR", message: msg.slice(0, 300) }, 500);
    } finally {
      // Drop reference immediately so GC reclaims upload buffer right after processing
      imageBytes = null;
    }
  },
};
