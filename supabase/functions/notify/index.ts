// Called by the database (private.notify_push in the push migration) for every new history row,
// chat message and reminder, never by the app. The shared secret is what keeps others out, so the
// platform's own token check is off for this function (supabase/config.toml).
import { createClient } from "npm:@supabase/supabase-js@2.45.4";
import { apnsConfig } from "./deliver.ts";
import { handle } from "./handler.ts";
import { databaseStore } from "./store.ts";

const service = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, {
  auth: { persistSession: false },
});

Deno.serve((request) =>
  handle(request, {
    store: databaseStore(service),
    secret: Deno.env.get("BARTE_WEBHOOK_SECRET"),
    apns: apnsConfig(Deno.env.toObject()),
  })
);
