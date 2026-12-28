// What the three kinds of push share: reading the group and its phones, and sending to them.
import { type ApnsConfig, type Device, send } from "./apns.ts";
import type { Message } from "./messages.ts";

export interface MemberRow {
  id: string;
  name: string;
  user_id: string | null;
}

export interface Group {
  name: string;
  currency: string;
  members: MemberRow[];
}

/** A phone, with the language its owner reads the app in. */
export type Phone = Device & { user_id: string; language: string | null };

/** The database as the pushes see it; swapped out in tests. */
export interface Store {
  /** Null when the group is gone. */
  group(id: string): Promise<Group | null>;
  /** The people who muted this group's chat. */
  mutedBy(groupId: string): Promise<string[]>;
  expenseTitle(id: string): Promise<string | undefined>;
  phones(userIds: string[]): Promise<Phone[]>;
  forget(tokens: string[]): Promise<void>;
}

export type Result = { sent: number; removed?: number; skipped?: string };

export const skipped = (reason: string): Result => ({ sent: 0, skipped: reason });

/** Sends to every phone of these people, each in its own language, and forgets phones that are gone. */
export async function deliver(
  store: Store,
  userIds: string[],
  messageFor: (phone: Phone) => Message | undefined,
  config: ApnsConfig | undefined,
  sendImpl: typeof send = send,
): Promise<Result> {
  if (userIds.length === 0) return skipped("no_recipients");
  if (!config) return skipped("not_configured");

  let sent = 0;
  const gone: string[] = [];
  await Promise.all((await store.phones(userIds)).map(async (phone) => {
    const message = messageFor(phone);
    if (!message) return;
    const outcome = await sendImpl(phone, message, config).catch((error) => {
      console.error("notify: send failed", error);
      return "failed" as const;
    });
    if (outcome === "sent") sent++;
    if (outcome === "gone") gone.push(phone.token);
  }));
  if (gone.length) await store.forget(gone);
  return { sent, removed: gone.length };
}

export function apnsConfig(env: Record<string, string | undefined>): ApnsConfig | undefined {
  // One .p8 key can carry both Sign in with Apple and APNs, so the Apple key is the fallback.
  const config = {
    teamId: env.APPLE_TEAM_ID ?? "",
    keyId: env.APNS_KEY_ID || env.APPLE_KEY_ID || "",
    privateKey: env.APNS_PRIVATE_KEY || env.APPLE_PRIVATE_KEY || "",
    topic: env.APNS_TOPIC || "com.iamginsley.barte",
  };
  return Object.values(config).every(Boolean) ? config : undefined;
}
