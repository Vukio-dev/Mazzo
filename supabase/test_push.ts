// The Edge Function, with Google, Firebase and the database replaced. Run it with `npx deno@2.1.4 test supabase/test_push.ts`,
// the version that Supabase runs.

import { deepStrictEqual as assertEquals, ok as assert, rejects } from "node:assert";
import { Buffer } from "node:buffer";
import { generateKeyPairSync, verify } from "node:crypto";
import { push } from "./functions/push/push.ts";

const keys = generateKeyPairSync("rsa", { modulusLength: 2048 });
const env: Record<string, string> = {
  PUSH_SECRET: "only the database knows it",
  FIREBASE_SERVICE_ACCOUNT: JSON.stringify({
    project_id: "mazzo",
    client_email: "push@example.com",
    private_key: keys.privateKey.export({ type: "pkcs8", format: "pem" }),
  }),
  SUPABASE_URL: "https://example.supabase.co",
  SUPABASE_SECRET_KEYS: '{"default": "secret key"}',
};
const gone = { error: { code: 404, status: "NOT_FOUND", details: [{ errorCode: "UNREGISTERED" }] } };

/** Sends to `phones` and returns the answer, what Firebase got, the assertion that Google got and what was removed. */
async function send(phones: string[], answers: Record<string, () => Response> = {}, secret = env.PUSH_SECRET, without = "", about = {}) {
  const messages: unknown[] = [], removed: string[] = [], assertions: string[] = [];
  const real = globalThis.fetch;
  globalThis.fetch = async (url, options) => {
    const request = new Request(url as string, options);
    if (request.url === "https://oauth2.googleapis.com/token") {
      assertions.push(new URLSearchParams(await request.text()).get("assertion")!);
      return answers.google?.() ?? Response.json({ access_token: "token" });
    }
    if (request.url === "https://fcm.googleapis.com/v1/projects/mazzo/messages:send") {
      assertEquals(request.headers.get("Authorization"), "Bearer token");
      const { message } = await request.json();
      messages.push(message);
      return answers[message.fid]?.() ?? Response.json({ name: "projects/mazzo/messages/1" });
    }
    assertEquals([request.method, request.headers.get("apikey")], ["DELETE", "secret key"]);
    removed.push(request.url);
    return new Response(null, { status: 204 });
  };
  try {
    const answer = await push(
      new Request("https://example.supabase.co/functions/v1/push", {
        method: "POST",
        headers: { "x-push-secret": secret },
        body: JSON.stringify({ kind: "RequestReceived", name: "Ana", ...about, phones: phones.map((fid) => ({ fid, signIn: `sign-in of ${fid}` })) }),
      }),
      (name) => name === without ? undefined : env[name],
    );
    return { status: answer.status, results: answer.ok ? await answer.json() : null, messages, removed, assertions };
  } finally {
    globalThis.fetch = real;
  }
}

Deno.test("every phone gets the kind, the name and the value of its sign-in, and nothing else", async () => {
  const { results, messages, removed } = await send(["one", "two"]);
  assertEquals(results, [200, 200]);
  assertEquals(removed, []);
  assertEquals(messages, ["one", "two"].map((fid) => ({
    fid,
    data: { kind: "RequestReceived", name: "Ana", signIn: `sign-in of ${fid}` },
    android: { priority: "HIGH" },
  })));
});

Deno.test("a push about a Trade brings its id", async () => {
  const { messages } = await send(["one"], {}, env.PUSH_SECRET, "", { kind: "TradeProposed", id: "a Trade" });
  assertEquals(messages, [
    { fid: "one", data: { kind: "TradeProposed", name: "Ana", id: "a Trade", signIn: "sign-in of one" }, android: { priority: "HIGH" } },
  ]);
});

Deno.test("a push about a Community brings its name and its id, and the name of a player only if there is one", async () => {
  for (const name of ["Ana", undefined]) {
    const { messages } = await send(["one"], {}, env.PUSH_SECRET, "", { kind: "JoinRequested", name, id: "a Community", community: "Shop" });
    assertEquals(messages, [{
      fid: "one",
      data: { kind: "JoinRequested", ...(name && { name }), id: "a Community", community: "Shop", signIn: "sign-in of one" },
      android: { priority: "HIGH" },
    }]);
  }
});

Deno.test("a push about a Report names nobody", async () => {
  const { messages } = await send(["one"], {}, env.PUSH_SECRET, "", { kind: "Report", name: undefined });
  assertEquals(messages, [{ fid: "one", data: { kind: "Report", signIn: "sign-in of one" }, android: { priority: "HIGH" } }]);
});

Deno.test("only who knows the secret can send", async () => {
  for (const [secret, without] of [["", ""], ["another", ""], ["", "PUSH_SECRET"]]) {
    const { status, messages, assertions } = await send(["one"], {}, secret, without);
    assertEquals([status, messages, assertions], [401, [], []]);
  }
});

Deno.test("a phone that Firebase no longer knows is removed, and one that only failed is not", async () => {
  const { results, removed } = await send(["a&b", "busy", "wrong", "lost", "fine"], {
    "a&b": () => Response.json(gone, { status: 404 }),
    busy: () => new Response("Unavailable", { status: 503 }),
    wrong: () => new Response("No such project", { status: 404 }),
    lost: () => {
      throw new Error("No connection");
    },
  });
  assertEquals(results, [404, 503, 404, "Error: No connection", 200]);
  assertEquals(removed, ["https://example.supabase.co/rest/v1/phones?fid=eq.a%26b"]);
});

Deno.test("Google gets a signed request that only allows sending messages", async () => {
  const [header, claims, signature] = (await send(["one"])).assertions[0].split(".");
  assert(verify("sha256", Buffer.from(`${header}.${claims}`), keys.publicKey, Buffer.from(signature, "base64url")));
  const { iss, scope, aud, iat, exp } = JSON.parse(Buffer.from(claims, "base64url").toString());
  assertEquals([iss, scope, aud, exp - iat], [
    "push@example.com", "https://www.googleapis.com/auth/firebase.messaging", "https://oauth2.googleapis.com/token", 3600,
  ]);
});

Deno.test("without a token nothing is sent and the call fails", () =>
  rejects(send(["one"], { google: () => new Response("invalid_grant", { status: 400 }) }), /400 invalid_grant/));
