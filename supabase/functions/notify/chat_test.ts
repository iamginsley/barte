// Chat pushes: wording, who gets them, muting.
import { expect } from "jsr:@std/expect@1.0.8";
import type { Device, send } from "./apns.ts";
import { type ChatMessageRow, composeChat, notifyChat, preview } from "./chat.ts";
import type { Message } from "./messages.ts";
import { payload } from "./apns.ts";
import type { Phone, Store } from "./deliver.ts";

const groupId = "11111111-2222-3333-4444-555555555555";
const members = [
  { id: "m-anna", name: "Anna", user_id: "u-anna" },
  { id: "m-ben", name: "Ben", user_id: "u-ben" },
  { id: "m-clara", name: "Clara", user_id: "u-clara" },
  { id: "m-david", name: "David", user_id: null },
];
const devices = [
  { token: "aa".repeat(32), environment: "sandbox", user_id: "u-anna" },
  { token: "bb".repeat(32), environment: "production", user_id: "u-ben" },
  { token: "cc".repeat(32), environment: "sandbox", user_id: "u-clara", language: "en-US" },
];
const config = { teamId: "T", keyId: "K", privateKey: "unused", topic: "com.iamginsley.barte" };

const message = (over: Partial<ChatMessageRow> = {}): ChatMessageRow => ({
  id: "msg1", group_id: groupId, member_id: "m-anna", author_id: "u-anna", body: "Wer hat Bargeld?", expense_id: null, ...over,
});

function fakeStore(muted: string[] = [], expenses: Record<string, string> = {}) {
  const forgotten: string[] = [];
  const store: Store = {
    group: () => Promise.resolve({ name: "Skiurlaub", currency: "EUR", members }),
    mutedBy: () => Promise.resolve(muted),
    expenseTitle: (id) => Promise.resolve(expenses[id]),
    phones: (users) => Promise.resolve(devices.filter((d) => users.includes(d.user_id)) as Phone[]),
    forget: (tokens) => Promise.resolve(void forgotten.push(...tokens)),
  };
  return { store, forgotten };
}

function recorder(outcome: (device: Device) => "sent" | "gone" = () => "sent") {
  const sent: { device: Device; message: Message }[] = [];
  const sendImpl = (async (device: Device, message: Message) => {
    sent.push({ device, message });
    return outcome(device);
  }) as typeof send;
  return { sent, sendImpl };
}

Deno.test("chat push: author and group as title, reply category, own thread", () => {
  const push = composeChat(message(), { name: "Skiurlaub" }, "Anna");
  expect(push.title).toBe("Anna · Skiurlaub");
  expect(push.body).toBe("Wer hat Bargeld?");
  expect(push.link).toBe(`barte://group/${groupId}/chat`);
  expect(push.threadId).toBe(`chat-${groupId}`);
  expect(payload(push).aps.category).toBe("CHAT_MESSAGE");
  expect(composeChat(message(), { name: "Skiurlaub" }, "Anna", "Pizza").body).toBe("Zu „Pizza“: Wer hat Bargeld?");
});

Deno.test("chat push in English", () => {
  expect(composeChat(message(), { name: "Ski Trip" }, "Anna", "Pizza", "en-GB").body).toBe("About “Pizza”: Wer hat Bargeld?");
  expect(composeChat(message(), { name: "Ski Trip" }, null, undefined, "en-GB").title).toBe("Someone · Ski Trip");
  expect(composeChat(message(), { name: "Skiurlaub" }, null).title).toBe("Jemand · Skiurlaub");
});

Deno.test("long messages are cut at a word", () => {
  expect(preview("kurz")).toBe("kurz");
  expect(preview("eins\n\nzwei")).toBe("eins zwei");
  const long = preview("wort ".repeat(60));
  expect(long.length).toBeLessThanOrEqual(182);
  expect(long.endsWith("wort …")).toBe(true);
});

Deno.test("everyone else with the app gets it, the author doesn't", async () => {
  const { store, forgotten } = fakeStore();
  const { sent, sendImpl } = recorder();
  expect(await notifyChat(store, message(), config, sendImpl)).toEqual({ sent: 2, removed: 0 });
  expect(sent.map((s) => s.device.token).sort()).toEqual(["bb".repeat(32), "cc".repeat(32)]);
});

Deno.test("muted chats stay quiet", async () => {
  const { sent, sendImpl } = recorder();
  await notifyChat(fakeStore(["u-ben"]).store, message(), config, sendImpl);
  expect(sent.map((s) => s.device.token)).toEqual(["cc".repeat(32)]);
  const allMuted = await notifyChat(fakeStore(["u-ben", "u-clara"]).store, message(), config, recorder().sendImpl);
  expect(allMuted).toEqual({ sent: 0, skipped: "no_recipients" });
});

Deno.test("a message about an expense names it", async () => {
  const { sent, sendImpl } = recorder();
  await notifyChat(fakeStore([], { e1: "Pizza" }).store, message({ expense_id: "e1", member_id: "m-ben", author_id: "u-ben" }), config, sendImpl);
  expect(sent.find((s) => s.device.token === "aa".repeat(32))!.message.body).toBe("Zu „Pizza“: Wer hat Bargeld?");
  expect(sent.find((s) => s.device.token === "cc".repeat(32))!.message.body).toBe("About “Pizza”: Wer hat Bargeld?");
  expect([...new Set(sent.map((s) => s.message.title))]).toEqual(["Ben · Skiurlaub"]);
});

Deno.test("deleted messages and missing configuration send nothing", async () => {
  expect(await notifyChat(fakeStore().store, message({ body: null }), config, recorder().sendImpl)).toEqual({ sent: 0, skipped: "deleted" });
  expect(await notifyChat(fakeStore().store, message(), undefined, recorder().sendImpl)).toEqual({ sent: 0, skipped: "not_configured" });
});

Deno.test("gone devices are forgotten", async () => {
  const { store, forgotten } = fakeStore();
  const result = await notifyChat(store, message(), config, recorder((d) => (d.token === "bb".repeat(32) ? "gone" : "sent")).sendImpl);
  expect(result).toEqual({ sent: 1, removed: 1 });
  expect(forgotten).toEqual(["bb".repeat(32)]);
});
