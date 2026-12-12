import test from "node:test";
import assert from "node:assert/strict";
import { createRequire } from "node:module";
import { webcrypto } from "node:crypto";
import {
  validateConfig, readReceipt, prepareReceipt, clearReceipt, submitDeletion, checkStatus,
} from "../public/deletion-core.mjs";

const require = createRequire(import.meta.url);
const { createHandler } = require("../../backend/account-deletion/handler.js");
const endpoint = "https://deletion.example.test/delete";
const firebase = { apiKey: "key", authDomain: "auth.example.test", projectId: "project", appId: "app" };

function storage() {
  const values = new Map();
  return {
    getItem: (key) => values.get(key) ?? null,
    setItem: (key, value) => values.set(key, value),
    removeItem: (key) => values.delete(key),
  };
}

test("configuration is disabled by default and rejects unsafe endpoint URLs", async () => {
  const { deletionConfig } = await import("../public/deletion-config.mjs");
  assert.equal(validateConfig(deletionConfig), false);
  assert.equal(validateConfig({ firebase, endpoint }), true);
  for (const unsafe of ["http://example.test", "https://user:pass@example.test", "https://example.test/?token=x", "https://example.test/#x", "bad"]) {
    assert.equal(validateConfig({ firebase, endpoint: unsafe }), false);
  }
  assert.equal(validateConfig({ firebase: { ...firebase, projectId: "" }, endpoint }), false);
});

test("receipt persists before use, retries reuse it, and other accounts and endpoints are blocked", () => {
  const store = storage();
  const receipt = prepareReceipt(store, endpoint, "user-a", webcrypto);
  assert.match(receipt, /^[A-Za-z0-9_-]{43}$/);
  assert.equal(readReceipt(store, endpoint).receipt, receipt);
  assert.equal(prepareReceipt(store, endpoint, "user-a", webcrypto), receipt);
  assert.throws(() => prepareReceipt(store, endpoint, "user-b", webcrypto), /different_account/);
  assert.throws(() => readReceipt(store, "https://another.example.test"), /receipt_invalid/);
  assert.throws(() => clearReceipt(store, endpoint, "different"), /receipt_invalid/);
  assert.equal(readReceipt(store, endpoint).receipt, receipt);
  clearReceipt(store, endpoint, receipt);
  assert.equal(readReceipt(store, endpoint), null);
});

test("storage failure or corrupt stored data never permits generating a replacement receipt", () => {
  const broken = storage();
  broken.setItem = () => { throw new Error("storage denied"); };
  assert.throws(() => prepareReceipt(broken, endpoint, "user", webcrypto), /storage denied/);
  const corrupt = storage();
  corrupt.setItem("syncrow-account-deletion-v1", "invalid");
  assert.throws(() => prepareReceipt(corrupt, endpoint, "user", webcrypto), /receipt_invalid/);
});

test("requests send only the expected credentials and classify failures without claiming completion", async () => {
  const receipt = "a".repeat(43);
  let request;
  const fetcher = async (url, options) => {
    request = { url, ...options };
    return { status: 200, json: async () => ({ status: "deleted" }) };
  };
  assert.equal(await submitDeletion(fetcher, endpoint, "token", receipt), "complete");
  assert.equal(request.url, endpoint);
  assert.equal(request.headers.Authorization, "Bearer token");
  assert.deepEqual(JSON.parse(request.body), { confirm: "delete", receipt });
  assert.equal(request.redirect, "error");
  assert.equal(request.credentials, "omit");
  assert.equal(request.referrerPolicy, "no-referrer");
  for (const [code, expected] of [[401, /reauthenticate/], [409, /receipt_conflict/], [503, /deletion_unknown/], [200, /deletion_unknown/]]) {
    await assert.rejects(submitDeletion(async () => ({ status: code, json: async () => ({}) }), endpoint, "token", receipt), expected);
  }
  await assert.rejects(checkStatus(async () => ({ status: 200, json: async () => ({ status: "deleted" }) }), endpoint, receipt), /status_unknown/);
  await assert.rejects(submitDeletion(async () => { throw new Error("offline"); }, endpoint, "token", receipt), /offline/);
});

test("draft handler supports a lost response, receipt status, and safe retry", async () => {
  const store = storage();
  const receipt = prepareReceipt(store, endpoint, "user-a", webcrypto);
  let deletionStatus = null;
  let calls = 0;
  const handler = createHandler({
    now: () => 1800000000000,
    verifyIdToken: async (token) => {
      assert.equal(token, "fresh-google-token");
      return { uid: "user-a", iat: 1800000000, auth_time: 1800000000, firebase: { sign_in_provider: "google.com" } };
    },
    deleteAccount: async (uid) => {
      assert.equal(uid, "user-a");
      calls++;
      deletionStatus = calls === 1 ? "in_progress" : "complete";
      if (calls === 1) throw new Error("interrupted");
    },
    getDeletionStatus: async () => deletionStatus,
  });
  const fetcher = async (_url, options) => {
    const request = {
      method: options.method,
      body: options.body && JSON.parse(options.body),
      get: (name) => name === "authorization" ? options.headers.Authorization :
        name === "origin" ? "https://syncrow.ing" : undefined,
    };
    const response = {
      set() { return this; },
      status(code) { this.code = code; return this; },
      json(body) { this.body = body; return this; },
    };
    await handler(request, response);
    return { status: response.code, json: async () => response.body };
  };
  assert.equal(await checkStatus(fetcher, endpoint, receipt), "not_found");
  await assert.rejects(submitDeletion(fetcher, endpoint, "fresh-google-token", receipt), /deletion_unknown/);
  assert.equal(await checkStatus(fetcher, endpoint, receipt), "in_progress");
  assert.equal(prepareReceipt(store, endpoint, "user-a", webcrypto), receipt);
  assert.equal(await submitDeletion(fetcher, endpoint, "fresh-google-token", receipt), "complete");
  assert.equal(await checkStatus(fetcher, endpoint, receipt), "complete");
});

test("a lost successful response can be confirmed without signing in again", async () => {
  const store = storage();
  const receipt = prepareReceipt(store, endpoint, "user-a", webcrypto);
  let state = null;
  const fetcher = async (_url, options) => {
    if (options.method === "POST") {
      state = "complete";
      throw new Error("connection lost after server completion");
    }
    assert.equal(options.headers.Authorization, `Receipt ${receipt}`);
    return { status: 200, json: async () => ({ status: state }) };
  };
  await assert.rejects(submitDeletion(fetcher, endpoint, "token", receipt), /connection lost/);
  assert.equal(readReceipt(store, endpoint).receipt, receipt);
  assert.equal(await checkStatus(fetcher, endpoint, receipt), "complete");
  clearReceipt(store, endpoint, receipt);
  assert.equal(readReceipt(store, endpoint), null);
});

test("unconfigured page disables all account actions in every supported language", async () => {
  const saved = new Map(["document", "navigator", "location"].map((key) => [key, Object.getOwnPropertyDescriptor(globalThis, key)]));
  const ids = ["language", "sign-in", "sign-out", "delete", "check", "confirm", "account", "status"];
  const elements = Object.fromEntries(ids.map((id) => [id, {
    disabled: false, checked: false, value: "", textContent: "",
    addEventListener(_type, callback) { this.listener = callback; },
  }]));
  const texts = ["title", "description", "warning", "anonymous", "local", "privacy", "confirm"]
    .map((key) => ({ dataset: { text: key }, textContent: "" }));
  const document = {
    documentElement: {},
    getElementById: (id) => elements[id],
    querySelectorAll: () => texts,
  };
  try {
    Object.defineProperty(globalThis, "document", { configurable: true, value: document });
    Object.defineProperty(globalThis, "navigator", { configurable: true, value: { language: "en" } });
    Object.defineProperty(globalThis, "location", { configurable: true, value: { origin: "https://syncrow.ing" } });
    await import("../public/deletion-page.mjs");
    for (const language of ["en", "fr", "de", "es", "it"]) {
      elements.language.value = language;
      elements.language.listener();
      assert.equal(document.documentElement.lang, language);
      assert.ok(texts.every((item) => item.textContent.length > 0));
      assert.ok(elements.status.textContent.length > 0);
      for (const id of ["sign-in", "sign-out", "delete", "check", "confirm"]) {
        assert.equal(elements[id].disabled, true, `${language}: ${id}`);
      }
    }
  } finally {
    for (const [key, descriptor] of saved) {
      if (descriptor) Object.defineProperty(globalThis, key, descriptor);
      else delete globalThis[key];
    }
  }
});
