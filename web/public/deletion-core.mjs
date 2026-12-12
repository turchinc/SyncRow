const STORAGE_KEY = "syncrow-account-deletion-v1";
const RECEIPT_PATTERN = /^[A-Za-z0-9_-]{43}$/;

export function validateConfig(config) {
  const firebase = config?.firebase;
  if (!firebase || !["apiKey", "authDomain", "projectId", "appId"].every(
    (key) => typeof firebase[key] === "string" && firebase[key].trim()
  )) return false;
  try {
    const url = new URL(config.endpoint);
    return url.protocol === "https:" && !url.username && !url.password && !url.search && !url.hash;
  } catch {
    return false;
  }
}

export function readReceipt(storage, endpoint) {
  const value = storage.getItem(STORAGE_KEY);
  if (value === null) return null;
  let saved;
  try {
    saved = JSON.parse(value);
  } catch {
    throw new Error("receipt_invalid");
  }
  if (!saved || saved.endpoint !== endpoint || typeof saved.uid !== "string" ||
      !saved.uid || !RECEIPT_PATTERN.test(saved.receipt)) {
    throw new Error("receipt_invalid");
  }
  return saved;
}

export function prepareReceipt(storage, endpoint, uid, crypto) {
  const existing = readReceipt(storage, endpoint);
  if (existing) {
    if (existing.uid !== uid) throw new Error("different_account");
    return existing.receipt;
  }
  const bytes = crypto.getRandomValues(new Uint8Array(32));
  const receipt = btoa(String.fromCharCode(...bytes))
    .replaceAll("+", "-").replaceAll("/", "_").replace(/=+$/, "");
  const saved = JSON.stringify({ endpoint, uid, receipt });
  storage.setItem(STORAGE_KEY, saved);
  if (storage.getItem(STORAGE_KEY) !== saved) throw new Error("receipt_storage_failed");
  return receipt;
}

export function clearReceipt(storage, endpoint, receipt) {
  const saved = readReceipt(storage, endpoint);
  if (saved?.receipt !== receipt) throw new Error("receipt_invalid");
  storage.removeItem(STORAGE_KEY);
}

async function request(fetcher, endpoint, options) {
  const response = await fetcher(endpoint, {
    ...options,
    cache: "no-store",
    credentials: "omit",
    redirect: "error",
    referrerPolicy: "no-referrer",
  });
  let body;
  try {
    body = await response.json();
  } catch {
    throw new Error("unexpected_response");
  }
  return { code: response.status, body };
}

export async function submitDeletion(fetcher, endpoint, token, receipt) {
  const result = await request(fetcher, endpoint, {
    method: "POST",
    headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
    body: JSON.stringify({ confirm: "delete", receipt }),
  });
  if (result.code === 200 && result.body?.status === "deleted") return "complete";
  if (result.code === 401) throw new Error("reauthenticate");
  if (result.code === 409) throw new Error("receipt_conflict");
  throw new Error("deletion_unknown");
}

export async function checkStatus(fetcher, endpoint, receipt) {
  const result = await request(fetcher, endpoint, {
    method: "GET",
    headers: { Authorization: `Receipt ${receipt}` },
  });
  if (result.code === 404) return "not_found";
  if (result.code === 200 && ["complete", "in_progress"].includes(result.body?.status)) {
    return result.body.status;
  }
  throw new Error("status_unknown");
}
