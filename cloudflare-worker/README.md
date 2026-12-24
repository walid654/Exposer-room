# Exposure Lens Blur Cloudflare Worker

Provides high-resolution subject & hair alpha mattes for the **Exposure** Android app via Cloudflare Images (`segment: "foreground"` / BiRefNet).

- **Works on Cloudflare Free plan**: Includes 5,000 unique image transformations/month for free. Returns HTTP `429` (`code: 9422`) if the monthly quota is exhausted so the Android app switches to on-device models automatically.
- **Zero persistent storage**: Uploaded image bytes are streamed in-memory into `env.IMAGES.input(...)` and discarded immediately after returning the PNG matte.
- **Zero secrets in APK**: Only the public `https://<worker>.<subdomain>.workers.dev` endpoint URL is used by the app.

## Quick Deploy

```bash
cd cloudflare-worker
npm install
npx wrangler login
npx wrangler deploy
```

Then enable **Images** in Cloudflare Dashboard (Free tier) if prompted, and paste your deployed `https://exposure-lens-blur-worker.<your-subdomain>.workers.dev` URL into Exposure -> **Edit -> Blur -> Worker Setup**.
