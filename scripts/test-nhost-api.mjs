#!/usr/bin/env node
// End-to-end check of the deployed Nhost project: Hasura permissions, the SQL functions as
// mutations, error messages and the shape of the data the app decodes.
//
// Uses the admin secret to create three throwaway users and then acts as each of them with the
// `user` role, exactly like the app. Everything it creates is removed again at the end.
//
//   NHOST_ADMIN_SECRET=… node scripts/test-nhost-api.mjs
//
// The admin secret is in the Nhost dashboard (Settings → Secrets); never commit it.
import { randomUUID } from "node:crypto";

const subdomain = process.env.NHOST_SUBDOMAIN ?? "uenqaayyhyrekjhojdwn";
const region = process.env.NHOST_REGION ?? "eu-central-1";
const secret = process.env.NHOST_ADMIN_SECRET;
if (!secret) {
  console.error("Set NHOST_ADMIN_SECRET.");
  process.exit(2);
}
const graphqlURL = `https://${subdomain}.graphql.${region}.nhost.run/v1`;
const hasuraURL = `https://${subdomain}.hasura.${region}.nhost.run`;

async function sql(statement) {
  const response = await fetch(`${hasuraURL}/v2/query`, {
    method: "POST",
    headers: { "content-type": "application/json", "x-hasura-admin-secret": secret },
    body: JSON.stringify({ type: "run_sql", args: { source: "default", sql: statement } }),
  });
  const body = await response.json();
  if (!response.ok) throw new Error(`run_sql: ${JSON.stringify(body)}`);
  return body;
}

async function gql(user, query, variables = {}) {
  const headers = { "content-type": "application/json", "x-hasura-admin-secret": secret };
  if (user) Object.assign(headers, { "x-hasura-role": "user", "x-hasura-user-id": user });
  const response = await fetch(graphqlURL, { method: "POST", headers, body: JSON.stringify({ query, variables }) });
  return response.json();
}

async function call(user, fn, args) {
  const body = await gql(user, `mutation Call($args: ${fn}_args!) { ${fn}(args: $args) { id code preview } }`, { args });
  if (body.errors) throw Object.assign(new Error(body.errors[0].message), { graphql: body.errors[0] });
  return body.data[fn][0];
}

let failures = 0;
function check(ok, label) {
  console.log(`${ok ? "✓" : "✗"} ${label}`);
  if (!ok) failures++;
}
async function fails(promise, message, label) {
  try {
    await promise;
    check(false, `${label} (no error)`);
  } catch (error) {
    check(error.message === message, `${label} → "${error.message}"`);
  }
}

const [a, b, c] = [randomUUID(), randomUUID(), randomUUID()];
const users = [a, b, c];

try {
  await sql(`insert into auth.users (id, locale, display_name) values ${users.map((id, i) => `('${id}', 'de', 'API-Test ${i}')`).join(", ")}`);

  // A creates a group; only A sees it.
  const { id: group } = await call(a, "create_group", {
    p_name: "API-Test", p_currency: "EUR", p_color: 0, p_my_name: "Anna", p_other_names: '{"Ben","Clara \\"C\\""}',
  });
  check(Boolean(group), "create_group returns the id");

  const groupsQuery = `{ groups { id invite_code members(order_by: { created_at: asc }) { id name user_id created_at } expenses { id participant_ids split_values created_at } } }`;
  const seenByA = (await gql(a, groupsQuery)).data.groups;
  check(seenByA.length === 1 && seenByA[0].members.length === 3, "A sees the group with three members");
  check(seenByA[0].members[2].name === 'Clara "C"', "names with quotes survive the array literal");
  check((await gql(b, groupsQuery)).data.groups.length === 0, "B sees no groups before joining");
  check((await gql(b, "{ members { id } expenses { id } }")).data.members.length === 0, "B sees no members before joining");

  const [anna, ben] = seenByA[0].members;
  const code = seenByA[0].invite_code;

  // Errors reach the app with the hint as the message.
  await fails(call(b, "add_member", { p_group_id: group, p_name: "Eve" }), "not_member", "outsider cannot add members");
  await fails(call(b, "preview_invite", { p_code: "NOPE1234" }), "invalid_code", "unknown invite code");

  // Users cannot write tables directly or read devices.
  const direct = await gql(a, `mutation { insert_groups_one(object: { name: "X" }) { id } }`);
  check(Boolean(direct.errors), "no direct inserts");
  const devices = await gql(a, `{ device_tokens { token } }`);
  check(Boolean(devices.errors), "device tokens are not readable");
  const results = await gql(a, `{ api_results { id } }`);
  check(Boolean(results.errors), "api_results is not a query root");

  // B previews and joins as Ben.
  const preview = await call(b, "preview_invite", { p_code: code.toLowerCase() });
  check(preview.preview?.name === "API-Test" && preview.preview.is_member === false, "preview as JSON object");
  await call(b, "join_group", { p_code: code, p_member_id: ben.id, p_name: null });
  check((await gql(b, groupsQuery)).data.groups.length === 1, "B sees the group after joining");

  // Expenses with arrays.
  const expense = randomUUID();
  await call(b, "save_expense", {
    p_id: expense, p_group_id: group, p_title: "Pizza", p_amount_cents: 3000, p_spent_on: "2026-11-07",
    p_payer_id: anna.id, p_participant_ids: `{${anna.id},${ben.id}}`, p_is_settlement: false,
    p_split_kind: "shares", p_split_values: "{2,1}",
  });
  const saved = (await gql(a, groupsQuery)).data.groups[0].expenses[0];
  check(Array.isArray(saved.participant_ids) && saved.participant_ids.length === 2, `participant_ids come back as a JSON array (${JSON.stringify(saved.participant_ids)})`);
  check(JSON.stringify(saved.split_values) === "[2,1]", `split_values come back as numbers (${JSON.stringify(saved.split_values)})`);
  console.log(`  timestamps look like ${saved.created_at}`);
  check((await gql(c, `{ expenses { id } }`)).data.expenses.length === 0, "outsider C sees no expenses");

  // Closing: visible to everyone in the group, and a new expense opens it again.
  await call(b, "set_group_closed", { p_group_id: group, p_closed: true });
  const closedAt = async (user) => (await gql(user, `{ groups { closed_at } }`)).data.groups[0]?.closed_at;
  check(Boolean(await closedAt(a)), "B closes the group, A sees it closed");
  await fails(call(c, "set_group_closed", { p_group_id: group, p_closed: true }), "not_member", "outsider cannot close");
  await call(a, "save_expense", {
    p_id: randomUUID(), p_group_id: group, p_title: "Nachzügler", p_amount_cents: 500, p_spent_on: "2026-11-08",
    p_payer_id: anna.id, p_participant_ids: `{${anna.id}}`, p_is_settlement: false, p_split_kind: "equal", p_split_values: null,
  });
  check((await closedAt(b)) === null, "a new expense reopens it");

  // History: written by the database, visible to members only, not writable by anyone.
  const history = async (user) => (await gql(user, `{ group_events(order_by: { created_at: asc }) { kind actor_name old new } }`)).data.group_events;
  const events = await history(a);
  check(events.some((e) => e.kind === "expense_added" && e.actor_name === "Ben"), "history shows who entered what");
  check(events.some((e) => e.kind === "group_closed") && events.some((e) => e.kind === "group_reopened"), "closing and reopening are in the history");
  check((await history(c)).length === 0, "outsiders see no history");
  const forged = await gql(a, `mutation { insert_group_events_one(object: { group_id: "${group}", kind: "expense_added" }) { id } }`);
  check(Boolean(forged.errors), "nobody can write history entries");
  const erased = await gql(a, `mutation { delete_group_events(where: {}) { affected_rows } }`);
  check(Boolean(erased.errors), "nobody can erase history");

  // Account names: the same in every group, app users can't be renamed by others.
  await call(b, "set_my_name", { p_name: "Benjamin" });
  const names = (await gql(a, groupsQuery)).data.groups[0].members.map((m) => m.name);
  check(names.includes("Benjamin") && !names.includes("Ben"), "B's account name shows in the group");
  const benID = (await gql(a, groupsQuery)).data.groups[0].members.find((m) => m.user_id === b).id;
  await fails(call(a, "rename_member", { p_member_id: benID, p_name: "X" }), "member_linked", "nobody renames an app user");
  check((await call(b, "sync_my_name", { p_fallback: "Ben" })).code === "Benjamin", "sync_my_name returns the account name");

  // Chat: members write and read, unread counts per person, outsiders see nothing.
  const messageID = randomUUID();
  await call(a, "send_message", { p_id: messageID, p_group_id: group, p_body: "  Wer hat Bargeld?  ", p_expense_id: null });
  await call(a, "send_message", { p_id: messageID, p_group_id: group, p_body: "Wer hat Bargeld?", p_expense_id: null });
  const chat = async (user) => (await gql(user, `{ chat_messages { id body author_id deleted_at } }`)).data.chat_messages;
  const seen = await chat(b);
  check(seen.length === 1 && seen[0].body === "Wer hat Bargeld?", "B reads A's message once, trimmed");
  check((await chat(c)).length === 0, "outsiders see no chat");
  const unread = async (user) => (await gql(user, `{ groups { unread_messages chat_states { muted } } }`)).data.groups[0];
  check((await unread(b))?.unread_messages === 1 && (await unread(a))?.unread_messages === 0, "unread_messages counts others' messages per person");
  await call(b, "mark_chat_read", { p_group_id: group });
  check((await unread(b))?.unread_messages === 0, "mark_chat_read clears it");
  await call(b, "set_chat_muted", { p_group_id: group, p_muted: true });
  check((await unread(b))?.chat_states[0]?.muted === true && (await unread(a))?.chat_states.every((s) => !s.muted), "muting is per person and private");
  await fails(call(c, "send_message", { p_id: randomUUID(), p_group_id: group, p_body: "Hi", p_expense_id: null }), "not_member", "outsider cannot write");
  await fails(call(b, "delete_message", { p_id: messageID }), "message_not_found", "B cannot delete A's message");
  const forgedMessage = await gql(b, `mutation { insert_chat_messages_one(object: { id: "${randomUUID()}", group_id: "${group}", author_id: "${a}", body: "fake" }) { id } }`);
  check(Boolean(forgedMessage.errors), "no direct inserts into the chat");
  await call(a, "delete_message", { p_id: messageID });
  check((await chat(b))[0]?.body === null && Boolean((await chat(b))[0]?.deleted_at), "deleting leaves a placeholder");

  // Payment details: visible within shared groups only.
  await call(a, "set_payment_details", { p_paypal: "annah", p_iban: null, p_account_holder: null });
  const paymentsQuery = `{ payment_details { user_id paypal } }`;
  check((await gql(b, paymentsQuery)).data.payment_details.some((p) => p.user_id === a), "B sees A's payment details");
  check((await gql(c, paymentsQuery)).data.payment_details.length === 0, "C sees no payment details");

  // Devices and functions without arguments.
  await call(a, "register_device", { p_token: "ab".repeat(32), p_environment: "sandbox" });
  await call(a, "register_device", { p_token: "ab".repeat(32), p_environment: "sandbox", p_language: "en-GB" });
  const language = (await sql(`select language from public.device_tokens where token = '${"ab".repeat(32)}'`)).result[1][0];
  check(language === "en-GB", "register_device stores the device language");
  const fcmToken = `API-Test:${"aB".repeat(32)}`;
  await call(a, "register_android_device", { p_token: fcmToken, p_language: "en-GB" });
  const platform = (await sql(`select platform from public.device_tokens where token = '${fcmToken}'`)).result[1][0];
  check(platform === "android", "register_android_device stores an Android phone");
  await call(a, "unregister_android_device", { p_token: fcmToken });
  const deleted = await gql(c, `mutation { delete_my_account { id } }`);
  check(!deleted.errors, "delete_my_account works without arguments");
  const remaining = (await sql(`select count(*) from auth.users where id = '${c}'`)).result[1][0];
  check(remaining === "0", "C's auth user is gone");

  // Nobody can delete a group for everyone; it goes away when the last app user leaves.
  const deleting = await gql(a, `mutation { delete_group(args: {p_group_id: "${group}"}) { id } }`);
  check(deleting.errors, "delete_group no longer exists");
  check((await gql(b, groupsQuery)).data.groups.length === 1, "the group is still there for B");
} catch (error) {
  console.error("✗ unexpected:", error.message, error.graphql ?? "");
  failures++;
} finally {
  const list = users.map((id) => `'${id}'`).join(", ");
  await sql(`delete from public.groups where id in (select group_id from public.members where user_id in (${list})); delete from auth.users where id in (${list});`)
    .catch((error) => console.error("cleanup failed:", error.message));
}

console.log(failures ? `${failures} check(s) failed.` : "All API checks passed.");
process.exit(failures ? 1 : 0);
