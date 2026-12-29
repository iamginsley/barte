// Pushes to Android phones: sign-in with the service account, the request, and which phone gets what.
import { decodeJwt, exportPKCS8, generateKeyPair } from "jose";
import { beforeEach, expect, test, vi } from "vitest";
import { type FcmConfig, fcmConfig, fcmPayload, resetFcmTokenCache, sendFcm } from "../_lib/fcm";
import type { Message } from "../_lib/messages";
import { pushConfig, send } from "../_lib/push";

const message: Message = { title: "WG", body: "Anna hat „Pizza“ bezahlt: 30,00 €", link: "barte://group/1", threadId: "1", passive: false };
const token = "dQw4w9WgXcQ:APA91b-Ab_cD";

async function testConfig(): Promise<FcmConfig> {
  const { privateKey } = await generateKeyPair("RS256", { extractable: true });
  return { projectId: "barte-test", clientEmail: "push@barte-test.iam.gserviceaccount.com", privateKey: await exportPKCS8(privateKey) };
}

/** Google's token endpoint and FCM; `answer` is what FCM says. */
function fakeGoogle(answer: () => Response = () => Response.json({ name: "projects/barte-test/messages/1" })) {
  const requests: { url: string; init: RequestInit }[] = [];
  const fetchImpl = (async (url: string, init: RequestInit) => {
    requests.push({ url, init });
    return url.includes("oauth2") ? Response.json({ access_token: "ya29.test", expires_in: 3600 }) : answer();
  }) as unknown as typeof fetch;
  return { requests, fetchImpl };
}

beforeEach(resetFcmTokenCache);

test("signs in once as the service account and sends to the project", async () => {
  const config = await testConfig();
  const { requests, fetchImpl } = fakeGoogle();
  expect(await sendFcm(token, message, config, fetchImpl)).toBe("sent");
  expect(await sendFcm(token, message, config, fetchImpl)).toBe("sent");
  expect(requests.map((r) => new URL(r.url).host)).toEqual(["oauth2.googleapis.com", "fcm.googleapis.com", "fcm.googleapis.com"]);

  const form = new URLSearchParams(requests[0].init.body as string);
  const claims = decodeJwt(form.get("assertion")!);
  expect(claims).toMatchObject({ iss: config.clientEmail, aud: "https://oauth2.googleapis.com/token", scope: "https://www.googleapis.com/auth/firebase.messaging" });
  expect(claims.exp! - claims.iat!).toBe(3600);
  expect(requests[1].url).toBe("https://fcm.googleapis.com/v1/projects/barte-test/messages:send");
  expect((requests[1].init.headers as Record<string, string>).authorization).toBe("Bearer ya29.test");
});

test("data only, as text, and quiet news without waking the phone", () => {
  expect(fcmPayload(token, message).message).toEqual({
    token,
    data: { title: "WG", body: message.body, link: "barte://group/1", threadId: "1", passive: "false" },
    android: { priority: "HIGH" },
  });
  const chat = fcmPayload(token, { ...message, passive: true, category: "CHAT_MESSAGE" }).message;
  expect(chat.data).toMatchObject({ passive: "true", category: "CHAT_MESSAGE" });
  expect(chat.android.priority).toBe("NORMAL");
});

test("removed apps are reported as gone, anything else as failed", async () => {
  const config = await testConfig();
  vi.spyOn(console, "error").mockImplementation(() => {});
  const outcome = (status: number, error: object) => sendFcm(token, message, config, fakeGoogle(() => Response.json({ error }, { status })).fetchImpl);
  expect(await outcome(404, { status: "NOT_FOUND", details: [{ errorCode: "UNREGISTERED" }] })).toBe("gone");
  expect(await outcome(403, { status: "PERMISSION_DENIED", details: [{ errorCode: "SENDER_ID_MISMATCH" }] })).toBe("gone");
  expect(await outcome(400, { status: "INVALID_ARGUMENT" })).toBe("failed");
  expect(await outcome(503, { status: "UNAVAILABLE" })).toBe("failed");
});

test("configuration: placeholders don't count, either service may be missing", () => {
  const fcm = { FCM_PROJECT_ID: "p", FCM_CLIENT_EMAIL: "e", FCM_PRIVATE_KEY: "a\\nb" };
  const apple = { APPLE_TEAM_ID: "T", APPLE_KEY_ID: "K", APPLE_PRIVATE_KEY: "P" };
  expect(fcmConfig(fcm)).toEqual({ projectId: "p", clientEmail: "e", privateKey: "a\nb" });
  expect(fcmConfig({ ...fcm, FCM_PRIVATE_KEY: "FIXME" })).toBeUndefined();
  expect(pushConfig({})).toBeUndefined();
  expect(pushConfig(apple)?.fcm).toBeUndefined();
  expect(pushConfig(apple)?.apns?.keyId).toBe("K");
  expect(pushConfig(fcm)?.apns).toBeUndefined();
});

test("an Android phone never goes to APNs, and is left out without Firebase", async () => {
  const apns = { teamId: "T", keyId: "K", privateKey: "not a key", topic: "com.iamginsley.barte" };
  // With this key APNs would throw; "failed" means it was never tried.
  expect(await send({ token, environment: "production", platform: "android" }, message, { apns })).toBe("failed");
  expect(await send({ token: "ab".repeat(32), environment: "production", platform: "ios" }, message, { fcm: await testConfig() })).toBe("failed");
});
