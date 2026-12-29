// Sends pushes to Android phones through the Firebase Cloud Messaging HTTP v1 API, signed in as a
// service account. Data-only messages: the app builds the notification itself (channel, reply field,
// quiet while that chat is open).
import { importPKCS8, SignJWT } from "jose";
import type { Outcome } from "./apns";
import type { Message } from "./messages";

/** From the service account's JSON key (Firebase console → Project settings → Service accounts). */
export interface FcmConfig {
  projectId: string;
  clientEmail: string;
  privateKey: string;
}

export function fcmConfig(env: NodeJS.ProcessEnv = process.env): FcmConfig | undefined {
  const config = {
    projectId: env.FCM_PROJECT_ID ?? "",
    clientEmail: env.FCM_CLIENT_EMAIL ?? "",
    // Copied out of the JSON file, line breaks may still be written as \n.
    privateKey: (env.FCM_PRIVATE_KEY ?? "").replaceAll("\\n", "\n"),
  };
  return Object.values(config).every((value) => value && value !== "FIXME") ? config : undefined;
}

const TOKEN_URL = "https://oauth2.googleapis.com/token";

let cached: { token: string; expiresAt: number; clientEmail: string } | undefined;

/** An OAuth access token for the service account; Google issues them for an hour. */
export async function accessToken(config: FcmConfig, fetchImpl: typeof fetch = fetch, now = Date.now()): Promise<string> {
  if (cached && cached.clientEmail === config.clientEmail && cached.expiresAt - now > 5 * 60_000) return cached.token;
  const issuedAt = Math.floor(now / 1000);
  const assertion = await new SignJWT({ scope: "https://www.googleapis.com/auth/firebase.messaging" })
    .setProtectedHeader({ alg: "RS256", typ: "JWT" })
    .setIssuer(config.clientEmail)
    .setAudience(TOKEN_URL)
    .setIssuedAt(issuedAt)
    .setExpirationTime(issuedAt + 3600)
    .sign(await importPKCS8(config.privateKey.trim(), "RS256"));
  const response = await fetchImpl(TOKEN_URL, {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion }).toString(),
    signal: AbortSignal.timeout(10_000),
  });
  if (!response.ok) throw new Error(`fcm: token request failed (${response.status})`);
  const body = (await response.json()) as { access_token: string; expires_in: number };
  cached = { token: body.access_token, expiresAt: now + body.expires_in * 1000, clientEmail: config.clientEmail };
  return cached.token;
}

/** What the app reads in PushMessage.of (Notifications.kt). FCM data values are always text. */
export function fcmPayload(token: string, message: Message) {
  return {
    message: {
      token,
      data: {
        title: message.title,
        body: message.body,
        link: message.link,
        threadId: message.threadId,
        passive: String(message.passive),
        ...(message.category ? { category: message.category } : {}),
      },
      // High priority wakes a sleeping phone; quiet news can wait until it is awake.
      android: { priority: message.passive ? "NORMAL" : "HIGH" },
    },
  };
}

export async function sendFcm(token: string, message: Message, config: FcmConfig, fetchImpl: typeof fetch = fetch): Promise<Outcome> {
  const response = await fetchImpl(`https://fcm.googleapis.com/v1/projects/${config.projectId}/messages:send`, {
    method: "POST",
    headers: { authorization: `Bearer ${await accessToken(config, fetchImpl)}`, "content-type": "application/json" },
    body: JSON.stringify(fcmPayload(token, message)),
    signal: AbortSignal.timeout(10_000),
  });
  if (response.ok) return "sent";
  const body = (await response.json().catch(() => undefined)) as
    | { error?: { status?: string; details?: { errorCode?: string }[] } }
    | undefined;
  const code = body?.error?.details?.find((detail) => detail.errorCode)?.errorCode ?? body?.error?.status;
  // UNREGISTERED: the app was removed. SENDER_ID_MISMATCH: a token from another Firebase project.
  if (code === "UNREGISTERED" || code === "SENDER_ID_MISMATCH") return "gone";
  console.error(`fcm: FCM ${response.status} ${code ?? ""}`);
  return "failed";
}

/** Only for tests. */
export function resetFcmTokenCache() {
  cached = undefined;
}
