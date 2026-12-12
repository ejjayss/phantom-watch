// developer-only announcement broadcast. gateway verifies the caller JWT
// (verify_jwt defaults on); this function additionally requires the
// developer role server-side, rate-limits, audit-logs, then FCMs the topic.

const SUPABASE_URL = Deno.env.get("SUPABASE_URL") ?? "";
const SERVICE_KEY = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
const ANON_KEY = Deno.env.get("SUPABASE_ANON_KEY") ?? "";

function b64url(bytes: Uint8Array): string {
  let bin = "";
  for (const b of bytes) bin += String.fromCharCode(b);
  return btoa(bin).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
}

function b64urlJson(value: unknown): string {
  return b64url(new TextEncoder().encode(JSON.stringify(value)));
}

function derFromPem(pem: string): Uint8Array {
  const body = pem
    .replace("-----BEGIN PRIVATE KEY-----", "")
    .replace("-----END PRIVATE KEY-----", "")
    .replace(/\s+/g, "");
  const bin = atob(body);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

let cached: { token: string; until: number } | null = null;

async function fcmAccessToken(sa: {
  client_email: string;
  private_key: string;
}): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  if (cached && cached.until > now + 60) return cached.token;

  const key = await crypto.subtle.importKey(
    "pkcs8",
    derFromPem(sa.private_key) as BufferSource,
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const unsigned = `${b64urlJson({ alg: "RS256", typ: "JWT" })}.${b64urlJson({
    iss: sa.client_email,
    sub: sa.client_email,
    aud: "https://oauth2.googleapis.com/token",
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    iat: now,
    exp: now + 3600,
  })}`;
  const sig = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    key,
    new TextEncoder().encode(unsigned),
  );
  const assertion = `${unsigned}.${b64url(new Uint8Array(sig))}`;

  const res = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });
  if (!res.ok) throw new Error(`token exchange ${res.status}`);
  const json = (await res.json()) as { access_token: string };
  cached = { token: json.access_token, until: now + 3600 };
  return json.access_token;
}

async function serviceRest(path: string, init: RequestInit = {}): Promise<unknown> {
  const res = await fetch(`${SUPABASE_URL}/rest/v1/${path}`, {
    ...init,
    headers: {
      apikey: SERVICE_KEY,
      authorization: `Bearer ${SERVICE_KEY}`,
      "content-type": "application/json",
      prefer: "return=representation",
      ...(init.headers ?? {}),
    },
  });
  const text = await res.text();
  if (!res.ok) throw new Error(`rest ${res.status} ${text.slice(0, 200)}`);
  return text ? JSON.parse(text) : null;
}

Deno.serve(async (req: Request) => {
  const json = (status: number, body: unknown) =>
    new Response(JSON.stringify(body), {
      status,
      headers: { "content-type": "application/json" },
    });

  if (req.method !== "POST") return json(405, { error: "method" });

  const auth = req.headers.get("authorization") ?? "";
  const callerToken = auth.startsWith("Bearer ") ? auth.slice(7) : "";
  if (!callerToken) return json(401, { error: "auth" });

  let payload: { title?: unknown; body?: unknown; image_url?: unknown };
  try {
    payload = await req.json();
  } catch {
    return json(400, { error: "bad json" });
  }
  const title = typeof payload.title === "string" ? payload.title.trim() : "";
  const body = typeof payload.body === "string" ? payload.body.trim() : "";
  const imageRaw = typeof payload.image_url === "string" ? payload.image_url.trim() : "";
  if (!title || title.length > 80) return json(400, { error: "title" });
  if (!body || body.length > 500) return json(400, { error: "body" });
  let imageUrl = "";
  if (imageRaw) {
    try {
      const u = new URL(imageRaw);
      if (u.protocol !== "https:") return json(400, { error: "image_url" });
      imageUrl = u.toString();
    } catch {
      return json(400, { error: "image_url" });
    }
  }

  try {
    // who is calling, really
    const userRes = await fetch(`${SUPABASE_URL}/auth/v1/user`, {
      headers: { apikey: ANON_KEY || SERVICE_KEY, authorization: auth },
    });
    if (!userRes.ok) return json(401, { error: "auth" });
    const user = (await userRes.json()) as { id?: string };
    if (!user.id) return json(401, { error: "auth" });

    const profiles = (await serviceRest(
      `profiles?user_id=eq.${user.id}&select=role`,
    )) as { role: string | null }[];
    if (profiles[0]?.role !== "developer") return json(403, { error: "role" });

    const recent = (await serviceRest(
      `announcements?actor_id=eq.${user.id}&created_at=gte.${new Date(Date.now() - 3600_000).toISOString()}&select=id`,
    )) as unknown[];
    if (recent.length >= 5) return json(429, { error: "rate" });

    const rows = (await serviceRest("announcements", {
      method: "POST",
      body: JSON.stringify({
        actor_id: user.id,
        title,
        body,
        image_url: imageUrl || null,
      }),
    })) as { id: number }[];
    const announcementId = rows[0].id;

    const saRaw = Deno.env.get("FCM_SERVICE_ACCOUNT_JSON") ?? "";
    if (!saRaw) throw new Error("fcm secret missing");
    const sa = JSON.parse(saRaw) as {
      client_email: string;
      private_key: string;
      project_id: string;
    };
    const access = await fcmAccessToken(sa);

    const send = await fetch(
      `https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`,
      {
        method: "POST",
        headers: {
          authorization: `Bearer ${access}`,
          "content-type": "application/json",
        },
        body: JSON.stringify({
          message: {
            topic: "announcements",
            data: {
              kind: "announcement",
              title,
              body,
              image_url: imageUrl,
              announcement_id: String(announcementId),
            },
            android: {
              priority: "high",
              collapse_key: `a:${announcementId}`,
            },
          },
        }),
      },
    );
    if (!send.ok) {
      const errText = await send.text().catch(() => "");
      console.error("broadcast fcm", errText.slice(0, 200));
      return json(502, { error: "fcm", announcement_id: announcementId });
    }
    return json(200, { ok: true, announcement_id: announcementId });
  } catch (e) {
    console.error("broadcast", e);
    return json(500, { error: "internal" });
  }
});
