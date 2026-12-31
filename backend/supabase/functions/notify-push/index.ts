// claims one notifications row and sends it via FCM HTTP v1 (data-only,
// high priority). pg_net fires this on insert; pg_cron re-posts rows still
// unsent after 5 attempts, so both paths funnel through the atomic claim.

const SUPABASE_URL = Deno.env.get("SUPABASE_URL") ?? "";
const SERVICE_KEY = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
const HOOK_SECRET = Deno.env.get("PUSH_WEBHOOK_SECRET") ?? "";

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

async function rest(path: string, init: RequestInit = {}): Promise<unknown> {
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

interface NotificationRow {
  id: number;
  user_id: string;
  kind: string;
  title: string;
  body: string;
  actor_id: string | null;
  actor_avatar: string | null;
  media_kind: string;
  tmdb_id: number;
  comment_id: number | null;
  root_id: number;
  sent_at: string | null;
  claimed_at: string | null;
  attempts: number;
  delivered_tokens: string[] | null;
}

Deno.serve(async (req: Request) => {
  const json = (status: number, body: unknown) =>
    new Response(JSON.stringify(body), {
      status,
      headers: { "content-type": "application/json" },
    });

  if (req.method !== "POST") return json(405, { error: "method" });
  if (!HOOK_SECRET || req.headers.get("x-push-secret") !== HOOK_SECRET) {
    return json(401, { error: "secret" });
  }

  let id: unknown;
  try {
    id = (await req.json())?.notification_id;
  } catch {
    return json(400, { error: "bad json" });
  }
  if (typeof id !== "number") return json(400, { error: "notification_id" });

  try {
    const rows = (await rest(
      `notifications?id=eq.${id}&select=*`,
    )) as NotificationRow[];
    const n = rows[0];
    if (!n) return json(404, { error: "not found" });
    if (n.sent_at) return json(200, { skipped: "sent" });

    const saRaw = Deno.env.get("FCM_SERVICE_ACCOUNT_JSON") ?? "";
    if (!saRaw) throw new Error("fcm secret missing");
    const sa = JSON.parse(saRaw) as {
      client_email: string;
      private_key: string;
      project_id: string;
    };
    const access = await fcmAccessToken(sa);

    // timed claim on top of the attempts lock: attempts alone does not keep a
    // second caller out while this one sends (it reads the incremented value
    // and passes too), so the row stays claimed for 3 minutes; a crash
    // mid-send leaves it retryable once the claim lapses
    const claimCutoff = new Date(Date.now() - 180_000).toISOString();
    const claimed = (await rest(
      `notifications?id=eq.${id}&sent_at=is.null&attempts=eq.${n.attempts}` +
        `&or=(claimed_at.is.null,claimed_at.lt.${claimCutoff})`,
      {
        method: "PATCH",
        body: JSON.stringify({
          attempts: n.attempts + 1,
          claimed_at: new Date().toISOString(),
          last_error: null,
        }),
      },
    )) as NotificationRow[];
    if (!claimed.length) return json(200, { skipped: "claimed" });

    const allTokens = (await rest(
      `device_tokens?user_id=eq.${n.user_id}&select=token`,
    )) as { token: string }[];
    const sentTokens = new Set(n.delivered_tokens ?? []);
    const tokens = allTokens.filter(({ token }) => !sentTokens.has(token));
    if (!allTokens.length) {
      await rest(`notifications?id=eq.${id}`, {
        method: "PATCH",
        body: JSON.stringify({
          sent_at: new Date().toISOString(),
          last_error: "no-tokens",
        }),
      });
      return json(200, { delivered: 0, reason: "no-tokens" });
    }

    const imagePath = n.comment_id
      ? ((await rest(
        `comments?id=eq.${n.comment_id}&select=image_path`,
      )) as { image_path: string | null }[])[0]?.image_path ?? ""
      : "";

    let delivered = 0;
    let invalid = 0;
    let lastErr = "";
    const okTokens: string[] = [];
    const failedTokens: string[] = [];
    for (const { token } of tokens) {
      const res = await fetch(
        `https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`,
        {
          method: "POST",
          headers: {
            authorization: `Bearer ${access}`,
            "content-type": "application/json",
          },
          body: JSON.stringify({
            message: {
              token,
              data: {
                kind: n.kind,
                title: n.title,
                body: n.body,
                avatar: n.actor_avatar ?? "",
                sender_id: n.actor_id ?? "",
                image_path: imagePath,
                media_kind: n.media_kind,
                tmdb_id: String(n.tmdb_id),
                comment_id: n.comment_id == null ? "" : String(n.comment_id),
                root_id: String(n.root_id),
                notification_id: String(n.id),
              },
              android: {
                priority: "high",
                collapse_key: `t:${n.root_id}`,
              },
            },
          }),
        },
      );
      if (res.ok) {
        delivered++;
        okTokens.push(token);
        continue;
      }
      const errText = await res.text().catch(() => "");
      const err = (() => {
        try {
          return JSON.parse(errText)?.error?.status ?? "";
        } catch {
          return "";
        }
      })() as string;
      lastErr = `${res.status} ${err}`.trim();
      if (err === "UNREGISTERED") {
        invalid++;
        await rest(`device_tokens?token=eq.${encodeURIComponent(token)}`, {
          method: "DELETE",
        }).catch(() => null);
      } else {
        failedTokens.push(token);
      }
    }

    const deliveredTokens = [...sentTokens, ...okTokens];
    if (failedTokens.length === 0) {
      await rest(`notifications?id=eq.${id}`, {
        method: "PATCH",
        body: JSON.stringify({
          sent_at: new Date().toISOString(),
          delivered_tokens: deliveredTokens,
          last_error: deliveredTokens.length ? null : "all-tokens-invalid",
        }),
      }).catch(() => null);
      return json(200, { delivered, invalid });
    }
    // successes stay recorded per device, so the sweep retries only failures
    await rest(`notifications?id=eq.${id}`, {
      method: "PATCH",
      body: JSON.stringify({
        delivered_tokens: deliveredTokens,
        last_error: lastErr,
      }),
    }).catch(() => null);
    return json(502, { delivered, failed: failedTokens.length, error: lastErr });
  } catch (e) {
    console.error("notify-push", e);
    await rest(`notifications?id=eq.${id}`, {
      method: "PATCH",
      body: JSON.stringify({ last_error: String(e).slice(0, 200) }),
    }).catch(() => null);
    return json(500, { error: "internal" });
  }
});
