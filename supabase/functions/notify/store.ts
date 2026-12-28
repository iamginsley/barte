// The Store backed by the project's database, read with the service role.
import type { SupabaseClient } from "npm:@supabase/supabase-js@2.45.4";
import type { Group, Phone, Store } from "./deliver.ts";

/** Failed queries throw, so a push is never sent to the wrong people because of half an answer. */
function unwrap<T>({ data, error }: { data: T; error: { message: string } | null }): T {
  if (error) throw new Error(error.message);
  return data;
}

export function databaseStore(db: SupabaseClient): Store {
  return {
    async group(id) {
      return unwrap(await db.from("groups").select("name, currency, members!members_group_id_fkey(id, name, user_id)").eq("id", id).maybeSingle()) as Group | null;
    },
    async mutedBy(groupId) {
      const rows = unwrap(await db.from("chat_states").select("user_id").eq("group_id", groupId).eq("muted", true));
      return (rows ?? []).map((row) => row.user_id as string);
    },
    async expenseTitle(id) {
      return unwrap(await db.from("expenses").select("title").eq("id", id).maybeSingle())?.title as string | undefined;
    },
    async phones(userIds) {
      return (unwrap(await db.from("device_tokens").select("token, environment, user_id, language").in("user_id", userIds)) ?? []) as Phone[];
    },
    async forget(tokens) {
      unwrap(await db.from("device_tokens").delete().in("token", tokens));
    },
  };
}
