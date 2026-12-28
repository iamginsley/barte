// Turns one row of public.reminders into a push for the person who was reminded, and nobody else.
// The amount was checked by remind() in the database; the text comes from here, not from the app.
import type { ApnsConfig, send } from "./apns.ts";
import { deliver, type Result, skipped, type Store } from "./deliver.ts";
import { compose } from "./messages.ts";

export interface ReminderRow {
  id: string;
  group_id: string;
  from_member: string;
  to_member: string;
  amount_cents: number;
}

export async function notifyReminder(
  store: Store,
  row: ReminderRow,
  config: ApnsConfig | undefined,
  sendImpl?: typeof send,
): Promise<Result> {
  const group = await store.group(row.group_id);
  if (!group) return skipped("group_gone");
  const from = group.members.find((m) => m.id === row.from_member);
  const to = group.members.find((m) => m.id === row.to_member);
  return await deliver(
    store,
    to?.user_id ? [to.user_id] : [],
    (phone) =>
      compose({
        kind: "reminder",
        group: group.name,
        groupId: row.group_id,
        actor: from?.name ?? null,
        currency: group.currency,
        amountCents: row.amount_cents,
      }, phone.language ?? "de"),
    config,
    sendImpl,
  );
}
