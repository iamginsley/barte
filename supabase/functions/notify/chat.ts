// Turns a new chat message (public.chat_messages) into push notifications for everyone else in
// the group who uses the app and hasn't muted the chat.
import type { ApnsConfig, send } from "./apns.ts";
import { deliver, type Result, skipped, type Store } from "./deliver.ts";
import { type Message, words } from "./messages.ts";

export interface ChatMessageRow {
  id: string;
  group_id: string;
  member_id: string | null;
  author_id: string;
  body: string | null;
  expense_id: string | null;
}

/** Long messages are cut at a word, so the banner stays readable; the app shows the rest. */
export function preview(body: string, limit = 180): string {
  const flat = body.replace(/\s+/g, " ").trim();
  if (flat.length <= limit) return flat;
  const cut = flat.slice(0, limit);
  const space = cut.lastIndexOf(" ");
  return `${(space > limit * 0.6 ? cut.slice(0, space) : cut).trimEnd()} …`;
}

/** "Anna" as the title, the group below it, and what was written; `tag` is the device's language. */
export function composeChat(
  row: ChatMessageRow,
  group: { name: string },
  author: string | null,
  expenseTitle?: string,
  tag = "de-DE",
): Message {
  const w = words(tag);
  const about = expenseTitle ? w.about(expenseTitle) : "";
  return {
    title: `${author ?? w.someone} · ${group.name}`,
    body: about + preview(row.body ?? ""),
    link: `barte://group/${row.group_id}/chat`,
    // One thread per chat, apart from the group's expense notifications.
    threadId: `chat-${row.group_id}`,
    passive: false,
    category: "CHAT_MESSAGE",
  };
}

export async function notifyChat(
  store: Store,
  row: ChatMessageRow,
  config: ApnsConfig | undefined,
  sendImpl?: typeof send,
): Promise<Result> {
  if (!row.body) return skipped("deleted");
  const group = await store.group(row.group_id);
  if (!group) return skipped("group_gone");

  const muted = new Set(await store.mutedBy(row.group_id));
  const users = group.members
    .map((m) => m.user_id)
    .filter((id): id is string => id !== null && id !== row.author_id && !muted.has(id));
  const author = group.members.find((m) => m.id === row.member_id)?.name ?? null;
  const expenseTitle = row.expense_id ? await store.expenseTitle(row.expense_id) : undefined;
  return await deliver(
    store,
    users,
    (phone) => composeChat(row, group, author, expenseTitle, phone.language ?? "de"),
    config,
    sendImpl,
  );
}
