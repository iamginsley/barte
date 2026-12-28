// Wording, APNs requests and who gets which push.
import { decodeProtectedHeader, exportPKCS8, generateKeyPair } from "npm:jose@5.9.6";
import { expect } from "jsr:@std/expect@1.0.8";
import { type ApnsConfig, type Device, payload, resetTokenCache, send, type Transport } from "./apns.ts";
import { compose, languageOf, type Message, money } from "./messages.ts";
import { apnsConfig, type Phone, type Store } from "./deliver.ts";
import { changesMoney, type GroupEventRow, notifyEvent, type Snapshot } from "./group_event.ts";
import { fromDatabase, handle } from "./handler.ts";
import { notifyReminder } from "./reminder.ts";

const group = { group: "WG Leopoldstraße", groupId: "11111111-2222-3333-4444-555555555555", currency: "EUR" };

Deno.test("amounts use German formatting in the group's currency", () => {
  expect(money(6400, "EUR")).toBe("64,00 €");
  expect(money(123456, "EUR")).toBe("1.234,56 €");
  expect(money(2850, "GBP")).toBe("28,50 £");
});

Deno.test("expense messages depend on who paid", () => {
  const expense = { kind: "expense_added" as const, ...group, actor: "Anna", title: "Tanken", amountCents: 6400 };
  const paidByActor = compose({ ...expense, payer: { type: "actor" } });
  expect(paidByActor.title).toBe("WG Leopoldstraße");
  expect(paidByActor.body).toBe("Anna hat „Tanken“ bezahlt: 64,00 €");
  expect(paidByActor.link).toBe(`barte://group/${group.groupId}`);
  expect(paidByActor.threadId).toBe(group.groupId);
  expect(compose({ ...expense, payer: { type: "recipient" } }).body).toBe("Anna hat „Tanken“ eingetragen, bezahlt von dir: 64,00 €");
  expect(compose({ ...expense, payer: { type: "other", name: "Ben" } }).body).toBe("Anna hat „Tanken“ eingetragen, bezahlt von Ben: 64,00 €");
});

Deno.test("settlement messages for the one who got the money and the one who paid", () => {
  const settlement = { kind: "settlement_added" as const, ...group, amountCents: 2000, from: "Max", to: "Lena" };
  expect(compose({ ...settlement, actor: "Max", actorIsFrom: true, recipient: "to" }).body).toBe("Max hat dir 20,00 € zurückgezahlt.");
  expect(compose({ ...settlement, actor: "Dominik", actorIsFrom: false, recipient: "to" }).body)
    .toBe("Dominik hat verbucht: Max hat dir 20,00 € zurückgezahlt.");
  const toPayer = compose({ ...settlement, actor: "Lena", actorIsFrom: false, recipient: "from" });
  expect(toPayer.body).toBe("Lena hat verbucht: Du hast Lena 20,00 € zurückgezahlt.");
  expect(toPayer.passive).toBe(true);
  expect(payload(toPayer).aps["interruption-level"]).toBe("passive");
  expect(payload(toPayer).aps.sound).toBeUndefined();
});

async function testConfig(): Promise<ApnsConfig> {
  const { privateKey } = await generateKeyPair("ES256", { extractable: true });
  return { teamId: "TEAM123456", keyId: "KEY1234567", privateKey: await exportPKCS8(privateKey), topic: "com.iamginsley.barte" };
}

Deno.test("APNs request: host, headers and token", async () => {
  resetTokenCache();
  const config = await testConfig();
  let seen: { origin: string; path: string; headers: Record<string, string>; body: string } | undefined;
  const transport: Transport = async (origin, path, headers, body) => {
    seen = { origin, path, headers, body };
    return { status: 200, body: "" };
  };
  const message = compose({ kind: "expense_added", ...group, actor: "Anna", title: "Tanken", amountCents: 6400, payer: { type: "actor" } });
  expect(await send({ token: "ab".repeat(32), environment: "sandbox" }, message, config, transport)).toBe("sent");
  expect(seen!.origin).toBe("https://api.sandbox.push.apple.com");
  expect(seen!.path).toBe(`/3/device/${"ab".repeat(32)}`);
  expect(seen!.headers["apns-topic"]).toBe("com.iamginsley.barte");
  expect(seen!.headers["apns-push-type"]).toBe("alert");
  expect(decodeProtectedHeader(seen!.headers.authorization.slice(7))).toEqual({ alg: "ES256", kid: "KEY1234567" });
  expect(JSON.parse(seen!.body).link).toBe(`barte://group/${group.groupId}`);
});

Deno.test("APNs: unregistered devices are reported as gone", async () => {
  resetTokenCache();
  const config = await testConfig();
  const respond = (status: number, reason: string): Transport => async () => ({ status, body: JSON.stringify({ reason }) });
  const message = compose({ kind: "expense_added", ...group, actor: "Anna", title: "X", amountCents: 100, payer: { type: "actor" } });
  const device = { token: "cd".repeat(32), environment: "production" as const };
  expect(await send(device, message, config, respond(410, "Unregistered"))).toBe("gone");
  expect(await send(device, message, config, respond(400, "BadDeviceToken"))).toBe("gone");
  expect(await send(device, message, config, respond(500, "InternalServerError"))).toBe("failed");
});

Deno.test("APNs config falls back to the Apple key and needs all values", () => {
  const env = { APPLE_TEAM_ID: "T", APPLE_KEY_ID: "K", APPLE_PRIVATE_KEY: "P" };
  expect(apnsConfig(env)).toEqual({ teamId: "T", keyId: "K", privateKey: "P", topic: "com.iamginsley.barte" });
  expect(apnsConfig({ ...env, APNS_KEY_ID: "N", APNS_PRIVATE_KEY: "Q" })?.keyId).toBe("N");
  expect(apnsConfig({ ...env, APPLE_PRIVATE_KEY: "" })).toBeUndefined();
  expect(apnsConfig({})).toBeUndefined();
});

Deno.test("new wording: edits, deletions and closing", () => {
  const changed = { kind: "expense_changed" as const, ...group, actor: "Anna", title: "Pizza" };
  expect(compose({ ...changed, change: { type: "amount", from: 4200, to: 2400 } }).body).toBe("Anna hat „Pizza“ geändert: 42,00 € → 24,00 €");
  expect(compose({ ...changed, change: { type: "payer", from: { type: "recipient" }, to: { type: "other", name: "Ben" } } }).body)
    .toBe("Anna hat „Pizza“ geändert: bezahlt von Ben statt dir");
  expect(compose({ ...changed, change: { type: "split" } }).body).toBe("Anna hat „Pizza“ geändert: neue Aufteilung");
  expect(compose({ kind: "expense_deleted", ...group, actor: "Anna", title: "Pizza", amountCents: 4200 }).body).toBe("Anna hat „Pizza“ gelöscht (42,00 €).");
  const settlement = { kind: "settlement_deleted" as const, ...group, actor: "Anna", amountCents: 2000, from: "Ben", to: "Anna", actorIsFrom: false };
  expect(compose({ ...settlement, recipient: "from" }).body).toBe("Anna hat einen Ausgleich gelöscht: 20,00 € von dir an Anna.");
  expect(compose({ ...settlement, recipient: "to" }).body).toBe("Anna hat einen Ausgleich gelöscht: 20,00 € von Ben an dich.");
  const closed = compose({ kind: "group_closed", ...group, actor: "Ben" });
  expect(closed.body).toBe("Ben hat die Gruppe abgeschlossen.");
  expect(closed.passive).toBe(true);
});

// English ---------------------------------------------------------------------------

Deno.test("the device's language picks the wording, its region the money format", () => {
  expect(languageOf("en-GB")).toBe("en");
  expect(languageOf("en")).toBe("en");
  expect(languageOf("de-AT")).toBe("de");
  expect(languageOf("fr-FR")).toBe("de"); // the app falls back to German, so do pushes
  expect(languageOf(null)).toBe("de");
  expect(languageOf("eng")).toBe("de");
  expect(money(123456, "EUR", "en-US")).toBe("€1,234.56");
  expect(money(2850, "GBP", "en-GB")).toBe("£28.50");
  expect(money(6400, "EUR", "de")).toBe("64,00 €");
  expect(money(6400, "EUR", "xx-not-a-tag-at-all!")).toBe("64,00 €");
});

Deno.test("English wording for every kind of push", () => {
  const en = "en-US";
  const expense = { kind: "expense_added" as const, ...group, actor: "Anna", title: "Gas", amountCents: 6400 };
  expect(compose({ ...expense, payer: { type: "actor" } }, en).body).toBe("Anna paid for “Gas”: €64.00");
  expect(compose({ ...expense, payer: { type: "recipient" } }, en).body).toBe("Anna added “Gas”, paid by you: €64.00");
  expect(compose({ ...expense, payer: { type: "other", name: "Ben" } }, en).body).toBe("Anna added “Gas”, paid by Ben: €64.00");
  expect(compose({ ...expense, actor: null, payer: { type: "actor" } }, en).body).toBe("Someone paid for “Gas”: €64.00");
  expect(compose({ ...expense, actor: null, payer: { type: "actor" } }).body).toBe("Jemand hat „Gas“ bezahlt: 64,00 €");

  const settlement = { kind: "settlement_added" as const, ...group, amountCents: 2000, from: "Max", to: "Lena" };
  expect(compose({ ...settlement, actor: "Max", actorIsFrom: true, recipient: "to" }, en).body).toBe("Max paid you back €20.00.");
  expect(compose({ ...settlement, actor: "Dominik", actorIsFrom: false, recipient: "to" }, en).body)
    .toBe("Dominik recorded: Max paid you back €20.00.");
  expect(compose({ ...settlement, actor: "Lena", actorIsFrom: false, recipient: "from" }, en).body)
    .toBe("Lena recorded: You paid Lena back €20.00.");

  const changed = { kind: "expense_changed" as const, ...group, actor: "Anna", title: "Pizza" };
  expect(compose({ ...changed, change: { type: "amount", from: 4200, to: 2400 } }, en).body).toBe("Anna changed “Pizza”: €42.00 → €24.00");
  expect(compose({ ...changed, change: { type: "payer", from: { type: "recipient" }, to: { type: "other", name: "Ben" } } }, en).body)
    .toBe("Anna changed “Pizza”: paid by Ben instead of you");
  expect(compose({ ...changed, change: { type: "split" } }, en).body).toBe("Anna changed “Pizza”: new split");
  expect(compose({ kind: "expense_deleted", ...group, actor: "Anna", title: "Pizza", amountCents: 4200 }, en).body).toBe("Anna deleted “Pizza” (€42.00).");
  const deleted = { kind: "settlement_deleted" as const, ...group, actor: "Anna", amountCents: 2000, from: "Ben", to: "Anna", actorIsFrom: false };
  expect(compose({ ...deleted, recipient: "from" }, en).body).toBe("Anna deleted a settlement: €20.00 from you to Anna.");
  expect(compose({ ...deleted, recipient: "to" }, en).body).toBe("Anna deleted a settlement: €20.00 from Ben to you.");
  const closed = compose({ kind: "group_closed", ...group, actor: "Ben" }, en);
  expect(closed.body).toBe("Ben closed the group.");
  expect(closed.passive).toBe(true);
  expect(closed.title).toBe("WG Leopoldstraße"); // names are what people typed, never translated
});

Deno.test("only the database, with the webhook secret, may trigger pushes", () => {
  expect(fromDatabase("s3cret", "s3cret")).toBe(true);
  expect(fromDatabase("wrong", "s3cret")).toBe(false);
  expect(fromDatabase(null, "s3cret")).toBe(false);
  expect(fromDatabase("anything", undefined)).toBe(false);
  expect(fromDatabase("", "")).toBe(false);
});

// Who gets a push --------------------------------------------------------------------

const ids = { anna: "m-anna", ben: "m-ben", clara: "m-clara" };
const members = [
  { id: ids.anna, name: "Anna", user_id: "u-anna" },
  { id: ids.ben, name: "Ben", user_id: "u-ben" },
  { id: ids.clara, name: "Clara", user_id: null },
];
// Ben has a German iPhone and an English iPad; Anna's phone predates the language column.
const devices = [
  { token: "aa".repeat(32), environment: "sandbox", user_id: "u-anna", language: null },
  { token: "bb".repeat(32), environment: "production", user_id: "u-ben", language: "de-DE" },
  { token: "bc".repeat(32), environment: "sandbox", user_id: "u-ben", language: "en-GB" },
];

/** A fake database that remembers which phones were forgotten. */
function fakeStore(groupExists = true) {
  const forgotten: string[] = [];
  const store: Store = {
    group: () => Promise.resolve(groupExists ? { name: "WG", currency: "EUR", members } : null),
    mutedBy: () => Promise.resolve([]),
    expenseTitle: () => Promise.resolve(undefined),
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

const config = { teamId: "T", keyId: "K", privateKey: "unused", topic: "com.iamginsley.barte" };

const snap = (over: Partial<Snapshot> = {}): Snapshot => ({
  title: "Pizza", amount_cents: 3000, payer_id: ids.anna, participant_ids: [ids.anna, ids.ben],
  is_settlement: false, split_kind: "equal", split_values: null, ...over,
});
const row = (kind: string, old: Snapshot | null, next: Snapshot | null, actor = "u-anna", actorName = "Anna"): GroupEventRow => ({
  id: "ev1", group_id: group.groupId, kind, actor_id: actor, actor_name: actorName, subject_id: "e1", old, new: next,
});
const bodies = (sent: { message: Message }[]) => [...new Set(sent.map((s) => s.message.body))];

Deno.test("the others involved get a push, the one who made the change doesn't", async () => {
  const { store, forgotten } = fakeStore();
  const { sent, sendImpl } = recorder();
  expect(await notifyEvent(store, row("expense_added", null, snap()), config, sendImpl)).toEqual({ sent: 2, removed: 0 });
  expect(sent.map((s) => s.device.token).sort()).toEqual(["bb".repeat(32), "bc".repeat(32)]);
  expect(bodies(sent)).toEqual(["Anna hat „Pizza“ bezahlt: 30,00 €", "Anna paid for “Pizza”: €30.00"]);
  expect(sent.find((s) => s.device.token === "bc".repeat(32))!.message.body).toBe("Anna paid for “Pizza”: €30.00");
});

Deno.test("people not part of the expense get nothing", async () => {
  const { sent, sendImpl } = recorder();
  const result = await notifyEvent(fakeStore().store, row("expense_added", null, snap({ participant_ids: [ids.clara] })), config, sendImpl);
  expect(result).toEqual({ sent: 0, skipped: "no_recipients" });
  expect(sent).toHaveLength(0);
});

Deno.test("an edit that changes money tells everyone involved before and after", async () => {
  const { sent, sendImpl } = recorder();
  // Ben lowers Anna's pizza and takes himself out of it: Anna was involved before, so she hears about it.
  await notifyEvent(fakeStore().store, row("expense_changed", snap(), snap({ amount_cents: 1500, participant_ids: [ids.anna] }), "u-ben", "Ben"), config, sendImpl);
  expect(sent.map((s) => s.device.token)).toEqual(["aa".repeat(32)]);
  expect(bodies(sent)).toEqual(["Ben hat „Pizza“ geändert: 30,00 € → 15,00 €"]);
});

Deno.test("a new payer reads from the recipient's side", async () => {
  const { sent, sendImpl } = recorder();
  await notifyEvent(fakeStore().store, row("expense_changed", snap(), snap({ payer_id: ids.ben })), config, sendImpl);
  expect(bodies(sent)).toEqual(["Anna hat „Pizza“ geändert: bezahlt von dir statt Anna", "Anna changed “Pizza”: paid by you instead of Anna"]);
});

Deno.test("title or date edits, renames and reopening stay quiet", async () => {
  const { sent, sendImpl } = recorder();
  const store = fakeStore().store;
  expect(changesMoney(snap(), snap({ title: "Pasta" }))).toBe(false);
  expect(changesMoney(snap(), snap({ participant_ids: [ids.ben, ids.anna] }))).toBe(false);
  expect(changesMoney(snap(), snap({ split_kind: "shares", split_values: [2, 1] }))).toBe(true);
  expect(await notifyEvent(store, row("expense_changed", snap(), snap({ title: "Pasta" })), config, sendImpl)).toEqual({ sent: 0, skipped: "quiet" });
  for (const kind of ["member_renamed", "group_reopened", "group_updated", "member_added"]) {
    expect(await notifyEvent(store, row(kind, null, null), config, sendImpl)).toEqual({ sent: 0, skipped: "quiet" });
  }
  expect(sent).toHaveLength(0);
});

Deno.test("deleting an expense or a payback is announced", async () => {
  const { sent, sendImpl } = recorder();
  await notifyEvent(fakeStore().store, row("expense_deleted", snap(), null, "u-ben", "Ben"), config, sendImpl);
  expect(bodies(sent)).toEqual(["Ben hat „Pizza“ gelöscht (30,00 €)."]);

  const payback = recorder();
  const settlement = snap({ title: "Ausgleich", amount_cents: 2000, payer_id: ids.ben, participant_ids: [ids.anna], is_settlement: true });
  await notifyEvent(fakeStore().store, row("settlement_deleted", settlement, null, "u-ben", "Ben"), config, payback.sendImpl);
  expect(bodies(payback.sent)).toEqual(["Ben hat einen Ausgleich gelöscht: 20,00 € von Ben an dich."]);
});

Deno.test("joining tells the others, above all who took over a typed-in name", async () => {
  const joined = { kind: "member_joined" as const, ...group, actor: "Benjamin", name: "Benjamin" };
  expect(compose({ ...joined, claimed: "Ben" }).body).toBe("Benjamin ist beigetreten und übernimmt „Ben“ mit allen Ausgaben.");
  expect(compose({ ...joined, claimed: null }).body).toBe("Benjamin ist der Gruppe beigetreten.");
  expect(compose({ ...joined, claimed: "Ben" }, "en-US").body).toBe("Benjamin joined and takes over “Ben” with all its expenses.");
  expect(compose({ ...joined, claimed: null }, "en-US").body).toBe("Benjamin joined the group.");

  const { sent, sendImpl } = recorder();
  const claim = { ...row("member_joined", null, null, "u-ben", "Ben"), old: { name: "Ben" } as Snapshot, new: { name: "Ben" } as Snapshot };
  await notifyEvent(fakeStore().store, claim, config, sendImpl);
  expect(sent.map((s) => s.device.token)).toEqual(["aa".repeat(32)]); // Anna hears it, Ben doesn't
  expect(bodies(sent)).toEqual(["Ben ist beigetreten und übernimmt „Ben“ mit allen Ausgaben."]);
  expect(sent[0].message.passive).toBe(false);
  for (const kind of ["member_left"]) {
    expect(await notifyEvent(fakeStore().store, row(kind, null, null), config, sendImpl)).toEqual({ sent: 0, skipped: "quiet" });
  }
});

Deno.test("closing reaches everyone with the app, quietly", async () => {
  const { sent, sendImpl } = recorder();
  await notifyEvent(fakeStore().store, row("group_closed", null, null), config, sendImpl);
  expect(sent.map((s) => s.device.token).sort()).toEqual(["bb".repeat(32), "bc".repeat(32)]);
  expect(sent.every((s) => s.message.passive)).toBe(true);
});

Deno.test("a payback reads from the receiver's side, and dead tokens are removed", async () => {
  const { store, forgotten } = fakeStore();
  const { sent, sendImpl } = recorder(() => "gone");
  const settlement = snap({ amount_cents: 2000, payer_id: ids.ben, participant_ids: [ids.anna], is_settlement: true });
  expect(await notifyEvent(store, row("settlement_added", null, settlement, "u-ben", "Ben"), config, sendImpl)).toEqual({ sent: 0, removed: 1 });
  expect(sent[0].message.body).toBe("Ben hat dir 20,00 € zurückgezahlt.");
  expect(forgotten).toEqual(["aa".repeat(32)]);
});

Deno.test("deleted groups and missing APNs keys send nothing", async () => {
  const { sendImpl, sent } = recorder();
  expect(await notifyEvent(fakeStore(false).store, row("expense_added", null, snap()), config, sendImpl)).toEqual({ sent: 0, skipped: "group_gone" });
  expect(await notifyEvent(fakeStore().store, row("expense_added", null, snap()), undefined, sendImpl)).toEqual({ sent: 0, skipped: "not_configured" });
  expect(sent).toHaveLength(0);
});

Deno.test("a reminder reaches only the one who owes, in their language, and opens settle-up", async () => {
  const reminder = { kind: "reminder" as const, ...group, actor: "Anna", amountCents: 3250 };
  expect(compose(reminder).body).toBe("Kleine Erinnerung von Anna: 32,50 € sind von dir noch offen.");
  expect(compose(reminder, "en-GB").body).toBe("A friendly reminder from Anna: you still owe €32.50.");
  expect(compose(reminder).link).toBe(`barte://group/${group.groupId}/settle`);
  expect(compose(reminder).passive).toBe(false);

  const { sent, sendImpl } = recorder();
  const row = { id: "r1", group_id: group.groupId, from_member: ids.anna, to_member: ids.ben, amount_cents: 3250 };
  expect(await notifyReminder(fakeStore().store, row, config, sendImpl)).toEqual({ sent: 2, removed: 0 });
  expect(sent.map((s) => s.device.token).sort()).toEqual(["bb".repeat(32), "bc".repeat(32)]);
  expect(bodies(sent).sort()).toEqual(["A friendly reminder from Anna: you still owe €32.50.", "Kleine Erinnerung von Anna: 32,50 € sind von dir noch offen."]);

  // Typed-in names have no phone; deleted groups and missing keys send nothing.
  expect(await notifyReminder(fakeStore().store, { ...row, to_member: ids.clara }, config, sendImpl)).toEqual({ sent: 0, skipped: "no_recipients" });
  expect(await notifyReminder(fakeStore(false).store, row, config, sendImpl)).toEqual({ sent: 0, skipped: "group_gone" });
  expect(await notifyReminder(fakeStore().store, row, undefined, sendImpl)).toEqual({ sent: 0, skipped: "not_configured" });
  expect(sent).toHaveLength(2);
});

Deno.test("the endpoint checks the secret and routes by table", async () => {
  const { sent, sendImpl } = recorder();
  const context = { store: fakeStore().store, secret: "s3cret", apns: config, sendImpl };
  const post = (body: unknown, secret?: string) =>
    handle(new Request("https://example.test/notify", {
      method: "POST", body: JSON.stringify(body), headers: secret ? { "x-webhook-secret": secret } : {},
    }), context);
  const event = { table: "group_events", record: row("expense_added", null, snap()) };

  expect((await post(event)).status).toBe(401);
  expect((await post(event, "wrong")).status).toBe(401);
  expect(sent).toHaveLength(0);
  expect(await (await post(event, "s3cret")).json()).toEqual({ sent: 2, removed: 0 });

  const chat = { id: "c1", group_id: group.groupId, member_id: ids.anna, author_id: "u-anna", body: "Hallo", expense_id: null };
  await post({ table: "chat_messages", record: chat }, "s3cret");
  expect(sent.at(-1)!.message.body).toBe("Hallo");
  const reminder = { id: "r1", group_id: group.groupId, from_member: ids.anna, to_member: ids.ben, amount_cents: 500 };
  await post({ table: "reminders", record: reminder }, "s3cret");
  expect(sent.at(-1)!.message.link).toBe(`barte://group/${group.groupId}/settle`);

  expect((await post({ table: "device_tokens", record: reminder }, "s3cret")).status).toBe(400);
  expect((await post({ table: "reminders" }, "s3cret")).status).toBe(400);
});
