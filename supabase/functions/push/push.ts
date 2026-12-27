// Sends what the database decided to Firebase, and removes the phones that no longer exist. It knows nothing of the kinds.

import { Buffer } from "node:buffer";
import { createHash, sign, timingSafeEqual } from "node:crypto";

/** The `id` is that of the Trade or the `community`, so that each one keeps a single notification. What an event lacks is not sent. */
type Event = { kind: string; name?: string; id?: string; community?: string; phones: { fid: string; signIn: string }[] };
type ServiceAccount = { project_id: string; client_email: string; private_key: string };
type Env = (name: string) => string | undefined;

/** Answers with the status that Firebase gave for each phone, which the database keeps for some hours in `net._http_response`. */
export async function push(request: Request, env: Env): Promise<Response> {
  const secret = env("PUSH_SECRET");
  if (!secret || !isSame(request.headers.get("x-push-secret") ?? "", secret)) return new Response(null, { status: 401 });

  const { kind, name, id, community, phones }: Event = await request.json();
  const account: ServiceAccount = JSON.parse(env("FIREBASE_SERVICE_ACCOUNT")!);
  const token = await accessToken(account);
  // One that fails does not stop the others, and nothing is retried.
  const results = await Promise.allSettled(phones.map(async ({ fid, signIn }) => {
    const answer = await fetch(`https://fcm.googleapis.com/v1/projects/${account.project_id}/messages:send`, {
      method: "POST",
      headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
      // Only data, so that the app decides what to show.
      body: JSON.stringify({ message: { fid, data: { kind, name, id, community, signIn }, android: { priority: "HIGH" } } }),
    });
    const text = await answer.text();
    if (answer.status === 404 && text.includes("UNREGISTERED")) await forget(fid, env);
    return answer.status;
  }));
  return Response.json(results.map((result) => result.status === "fulfilled" ? result.value : String(result.reason)));
}

/** By their hashes, which have the same length, so that the time it takes says nothing about the secret. */
function isSame(one: string, other: string) {
  const [first, second] = [one, other].map((text) => createHash("sha256").update(text).digest());
  return timingSafeEqual(first, second);
}

async function forget(fid: string, env: Env) {
  const answer = await fetch(`${env("SUPABASE_URL")}/rest/v1/phones?fid=eq.${encodeURIComponent(fid)}`, {
    method: "DELETE",
    headers: { apikey: JSON.parse(env("SUPABASE_SECRET_KEYS")!).default },
  });
  await answer.body?.cancel();
  if (!answer.ok) throw new Error(`The phone was not removed: ${answer.status}`);
}

/** Exchanges the key of the service account for a token that lasts an hour and only sends messages. */
async function accessToken({ client_email, private_key }: ServiceAccount): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  const url = "https://oauth2.googleapis.com/token";
  const claims = { iss: client_email, scope: "https://www.googleapis.com/auth/firebase.messaging", aud: url, iat: now, exp: now + 3600 };
  const unsigned = [{ alg: "RS256", typ: "JWT" }, claims].map((part) => Buffer.from(JSON.stringify(part)).toString("base64url")).join(".");
  const signature = sign("sha256", Buffer.from(unsigned), private_key).toString("base64url");
  const answer = await fetch(url, {
    method: "POST",
    body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion: `${unsigned}.${signature}` }),
  });
  if (!answer.ok) throw new Error(`Google gave no token: ${answer.status} ${await answer.text()}`);
  return (await answer.json()).access_token;
}
