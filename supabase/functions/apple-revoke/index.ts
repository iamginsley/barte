// POST { "authorization_code": "..." } with the user's access token, right before the app deletes the
// account (App Store Review Guideline 5.1.1(v)). Revokes the Sign in with Apple link.
//
// Checks the token itself (verify_jwt is off in supabase/config.toml), which works with both the old
// and the new Supabase API and signing keys.
import { createClient } from "npm:@supabase/supabase-js@2.45.4";
import { AppleError, revokeWithAuthorizationCode } from "./apple.ts";

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });

async function isSignedIn(request: Request): Promise<boolean> {
  const token = request.headers.get("Authorization")?.match(/^Bearer (.+)$/)?.[1];
  if (!token) return false;
  const auth = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_ANON_KEY")!, {
    auth: { persistSession: false },
  }).auth;
  const { data } = await auth.getUser(token);
  return Boolean(data.user);
}

Deno.serve(async (request) => {
  if (request.method !== "POST") return json({ error: "method_not_allowed" }, 405);
  if (!(await isSignedIn(request))) return json({ error: "unauthorized" }, 401);

  const config = {
    teamId: Deno.env.get("APPLE_TEAM_ID") ?? "",
    keyId: Deno.env.get("APPLE_KEY_ID") ?? "",
    clientId: Deno.env.get("APPLE_CLIENT_ID") ?? "com.iamginsley.barte",
    privateKey: Deno.env.get("APPLE_PRIVATE_KEY") ?? "",
  };
  if (Object.values(config).some((value) => !value)) {
    console.error("apple-revoke: APPLE_* secrets are missing");
    return json({ error: "not_configured" }, 500);
  }

  let code: unknown;
  try {
    ({ authorization_code: code } = await request.json());
  } catch {
    return json({ error: "invalid_body" }, 400);
  }
  if (typeof code !== "string" || code.length === 0) return json({ error: "missing_authorization_code" }, 400);

  try {
    await revokeWithAuthorizationCode(code, config);
    return json({ revoked: true });
  } catch (error) {
    if (error instanceof AppleError) {
      console.error(`apple-revoke: ${error.code} (${error.status ?? "-"})`);
      return json({ error: error.code }, 502);
    }
    console.error("apple-revoke: unexpected error", error);
    return json({ error: "internal" }, 500);
  }
});
