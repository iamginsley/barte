import { createHash, timingSafeEqual } from "node:crypto";
import type { ApnsConfig, send } from "./apns.ts";
import { notifyChat } from "./chat.ts";
import type { Result, Store } from "./deliver.ts";
import { notifyEvent } from "./group_event.ts";
import { notifyReminder } from "./reminder.ts";

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });

const digest = (value: string) => createHash("sha256").update(value).digest();

/** Only the database knows the secret, so nobody can send pushes in others' names. */
export function fromDatabase(header: string | null, secret: string | undefined): boolean {
  return Boolean(header) && Boolean(secret) && timingSafeEqual(digest(header!), digest(secret!));
}

interface Context {
  store: Store;
  secret: string | undefined;
  apns: ApnsConfig | undefined;
  sendImpl?: typeof send;
}

export async function handle(request: Request, { store, secret, apns, sendImpl }: Context): Promise<Response> {
  if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405);
  if (!fromDatabase(request.headers.get("x-webhook-secret"), secret)) return json({ error: "unauthorized" }, 401);

  // deno-lint-ignore no-explicit-any
  let body: { table?: string; record?: any };
  try {
    body = await request.json();
  } catch {
    return json({ error: "invalid_body" }, 400);
  }
  const { table, record } = body ?? {};
  if (!record?.group_id) return json({ error: "missing_record" }, 400);

  try {
    let result: Result;
    switch (table) {
      case "group_events":
        result = await notifyEvent(store, record, apns, sendImpl);
        break;
      case "chat_messages":
        result = await notifyChat(store, record, apns, sendImpl);
        break;
      case "reminders":
        result = await notifyReminder(store, record, apns, sendImpl);
        break;
      default:
        return json({ error: "unknown_table" }, 400);
    }
    return json(result);
  } catch (error) {
    console.error(`notify: ${table} failed`, error);
    return json({ error: "internal" }, 500);
  }
}
