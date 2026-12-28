// End-to-end check of a real Supabase project: rules, SQL functions, error hints and live updates,
// exactly as the app uses them. The SQL tests cover the rules in depth; this checks the project's setup.
//
// Creates three throwaway people, acts as each of them, and removes them and their group at the end.
// They sign in with a password, so leave the Email provider on until this has passed.
//
//   SUPABASE_URL=https://….supabase.co SUPABASE_ANON_KEY=… SUPABASE_SERVICE_ROLE_KEY=… \
//     deno run --no-lock --allow-net --allow-env scripts/test-supabase-api.ts
//
// The service role (secret) key is in the dashboard under Project Settings → API Keys; never commit it.
import { createClient, type SupabaseClient } from "npm:@supabase/supabase-js@2.45.4";

const [url, anonKey, serviceKey] = ["SUPABASE_URL", "SUPABASE_ANON_KEY", "SUPABASE_SERVICE_ROLE_KEY"].map((name) => {
  const value = Deno.env.get(name);
  if (!value) {
    console.error(`Set ${name}.`);
    Deno.exit(2);
  }
  return value;
});
const options = { auth: { persistSession: false, autoRefreshToken: false } };
const admin = createClient(url, serviceKey, options);

let failures = 0;
function check(ok: boolean, label: string) {
  console.log(`${ok ? "✓" : "✗"} ${label}`);
  if (!ok) failures++;
}

const people: { id: string; client: SupabaseClient }[] = [];
async function person(): Promise<{ id: string; client: SupabaseClient }> {
  const credentials = { email: `barte-api-test-${crypto.randomUUID()}@example.com`, password: crypto.randomUUID() };
  const created = await admin.auth.admin.createUser({ ...credentials, email_confirm: true });
  if (created.error) throw created.error;
  const client = createClient(url, anonKey, options);
  const entry = { id: created.data.user.id, client };
  people.push(entry);
  const { error } = await client.auth.signInWithPassword(credentials);
  if (error) throw error;
  return entry;
}

// deno-lint-ignore no-explicit-any
async function call(client: SupabaseClient, name: string, args: Record<string, unknown> = {}): Promise<any> {
  const { data, error } = await client.rpc(name, args);
  if (error) throw error;
  return data;
}
async function fails(promise: Promise<unknown>, hint: string, label: string) {
  try {
    await promise;
    check(false, `${label} (no error)`);
  } catch (error) {
    check((error as { hint?: string }).hint === hint, `${label} → ${(error as { hint?: string }).hint}`);
  }
}
async function until(condition: () => boolean, seconds = 15): Promise<boolean> {
  for (let i = 0; i < seconds * 10 && !condition(); i++) await new Promise((done) => setTimeout(done, 100));
  return condition();
}

try {
  const a = await person(), b = await person(), c = await person();

  const group = await call(a.client, "create_group", {
    p_name: "API-Test", p_currency: "EUR", p_color: 0, p_my_name: "Anna", p_other_names: ["Ben", 'Clara "C"'],
  });
  const [seen] = await call(a.client, "my_groups");
  check(seen?.id === group && seen.members.length === 3, "A sees the new group with three members");
  check(seen.members[2].name === 'Clara "C"', "names with quotes survive");
  check((await call(b.client, "my_groups")).length === 0, "B sees nothing before joining");
  const [anna, ben] = seen.members;

  await fails(call(b.client, "add_member", { p_group_id: group, p_name: "Eve" }), "not_member", "outsiders cannot add members");
  await fails(call(b.client, "preview_invite", { p_code: "NOPE1234" }), "invalid_code", "unknown invite code");
  check((await call(b.client, "preview_invite", { p_code: seen.invite_code.toLowerCase() })).name === "API-Test", "preview by code");
  await call(b.client, "join_group", { p_code: seen.invite_code, p_member_id: ben.id, p_name: "Ben" });
  check((await call(b.client, "my_groups")).length === 1, "B sees the group after joining");

  // Live updates: B and the outsider C listen while A adds an expense.
  const heard = { b: 0, c: 0 };
  let joined = 0;
  for (const [key, client] of [["b", b.client], ["c", c.client]] as const) {
    const { data } = await client.auth.getSession();
    client.realtime.setAuth(data.session!.access_token);
    client.channel(`test-${key}`)
      .on("postgres_changes", { event: "INSERT", schema: "public", table: "group_events" }, () => heard[key]++)
      .subscribe((status) => {
        if (status === "SUBSCRIBED") joined++;
      });
  }
  check(await until(() => joined === 2), "Realtime accepts both subscriptions");
  await new Promise((done) => setTimeout(done, 3000)); // The server starts listening shortly after the join.

  const expense = crypto.randomUUID();
  await call(a.client, "save_expense", {
    p_id: expense, p_group_id: group, p_title: "Pizza", p_amount_cents: 3000, p_spent_on: "2026-11-07",
    p_payer_id: anna.id, p_participant_ids: [ben.id, anna.id], p_is_settlement: false, p_split_kind: "shares", p_split_values: [2, 1],
  });
  check(await until(() => heard.b > 0), "B hears about the expense live");
  check(heard.c === 0, "the outsider hears nothing");

  const [shared] = await call(b.client, "my_groups");
  check(JSON.stringify(shared.expenses[0]?.split_values) === "[2,1]", "B sees the expense with its split");
  await fails(call(b.client, "leave_group", { p_group_id: group }), "open_balance", "nobody leaves with open amounts");

  const history = await b.client.from("group_events").select("kind, actor_name").eq("group_id", group).order("created_at", { ascending: false }).limit(1);
  check(history.data?.[0]?.kind === "expense_added" && history.data[0].actor_name === "Anna", "the history says who did it");

  await call(a.client, "send_message", { p_id: crypto.randomUUID(), p_group_id: group, p_body: "Hallo", p_expense_id: null });
  check((await call(b.client, "my_groups"))[0].unread_messages === 1, "the message is unread for B");
  await call(a.client, "set_payment_details", { p_paypal: "annah", p_iban: null, p_account_holder: null });
  check((await b.client.from("payment_details").select("paypal")).data?.[0]?.paypal === "annah", "B sees how A wants to be paid");

  for (const table of ["groups", "members", "expenses", "group_events", "chat_messages", "payment_details"]) {
    const { data, error } = await c.client.from(table).select("*");
    check(!error && data.length === 0, `the outsider sees no ${table}`);
  }
  for (const table of ["device_tokens", "reminders", "profiles"]) {
    check(Boolean((await a.client.from(table).select("*")).error), `${table} is not readable`);
  }
  check(Boolean((await a.client.from("expenses").update({ amount_cents: 1 }).eq("id", expense)).error), "no direct edits");
  check(Boolean((await createClient(url, anonKey, options).rpc("my_groups")).error), "signed out, nothing works");

  await call(c.client, "delete_my_account");
  check(Boolean((await admin.auth.admin.getUserById(c.id)).error), "deleting the account removes the user");

  // The functions are deployed and refuse strangers.
  for (const name of ["notify", "apple-revoke"]) {
    const response = await fetch(`${url}/functions/v1/${name}`, { method: "POST", body: "{}", headers: { apikey: anonKey } });
    await response.body?.cancel();
    check(response.status === 401, `${name} is deployed and refuses strangers (${response.status})`);
  }
} catch (error) {
  console.error("✗ unexpected:", error);
  failures++;
} finally {
  for (const { id, client } of people) {
    await client.rpc("delete_my_account"); // Takes the group along once nobody is left in it.
    await client.removeAllChannels();
    await admin.auth.admin.deleteUser(id); // Already gone unless something failed above.
  }
}
console.log(failures ? `${failures} check(s) failed.` : "All API checks passed.");
Deno.exit(failures ? 1 : 0);
