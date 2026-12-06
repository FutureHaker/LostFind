const assert = require("node:assert/strict");

const project = "demo-lostfind";
const authHost = "http://127.0.0.1:9099";
const firestore = `http://127.0.0.1:8080/v1/projects/${project}/databases/(default)/documents`;
const functions = `http://127.0.0.1:5001/${project}/us-central1`;

async function json(url, { token, body, method = body ? "POST" : "GET" } = {}) {
  const response = await fetch(url, {
    method,
    headers: { "Content-Type": "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    body: body ? JSON.stringify(body) : undefined
  });
  return { status: response.status, data: await response.json() };
}

async function login(name) {
  const response = await json(`${authHost}/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=demo`, {
    body: { email: `${name}@lostfind.example`, password: "LostFindDemo26", returnSecureToken: true }
  });
  assert.equal(response.status, 200, JSON.stringify(response.data));
  return response.data.idToken;
}

function call(token, name, data) {
  return json(`${functions}/${name}`, { token, body: { data } });
}

async function run() {
  const [finder, claimant, outsider, admin] = await Promise.all(["user1", "user2", "user3", "admin"].map(login));
  const example = await json(`${firestore}/posts/example-1`, { token: finder });
  assert.equal(example.status, 200);
  const make = await call(claimant, "claimItem", { post: "example-1", proof: "İç bölümde mavi bir etiket var." });
  assert.equal(make.status, 200, JSON.stringify(make.data));
  const id = make.data.result.id;
  assert.equal((await json(`${firestore}/claims/${id}`, { token: outsider })).status, 403);
  assert.equal((await call(outsider, "reviewClaim", { id, action: "approve" })).status, 403);
  assert.equal((await call(finder, "reviewClaim", { id, action: "approve" })).status, 200);
  assert.equal((await json(`${firestore}/handoffCodes/${id}`, { token: finder })).status, 403);
  const secret = await json(`${firestore}/handoffCodes/${id}`, { token: claimant });
  assert.equal(secret.status, 200);
  const code = secret.data.fields.code.stringValue;
  assert.equal((await call(finder, "reviewClaim", { id, action: "finish", code: "000000" })).status, 400);
  assert.equal((await call(finder, "reviewClaim", { id, action: "finish", code })).status, 200);
  assert.equal((await call(finder, "reviewClaim", { id, action: "finish", code })).status, 400);
  const returned = await json(`${firestore}/posts/example-1`, { token: claimant });
  assert.equal(returned.data.fields.status.stringValue, "RETURNED");

  const cart = { items: [{ id: "product-1", quantity: 1, expectedPrice: 4500 }], requestId: "smoke-first" };
  const checkout = await call(claimant, "checkout", cart);
  assert.equal(checkout.status, 200, JSON.stringify(checkout.data));
  assert.equal((await call(claimant, "checkout", cart)).data.result.id, checkout.data.result.id);
  assert.equal((await call(outsider, "checkout", { ...cart, requestId: "smoke-second" })).status, 400);
  const order = await json(`${firestore}/orders/${checkout.data.result.id}`, { token: admin });
  assert.equal(order.status, 200);
  assert.equal(order.data.fields.total.integerValue, "4500");
  assert.equal((await json(`${firestore}/orders/${checkout.data.result.id}`, { token: outsider })).status, 403);
  assert.equal((await call(admin, "changeStatus", { action: "freeze", target: "demo-user-3" })).status, 200);
  assert.equal((await json(`${firestore}/posts/example-2`, { token: outsider })).status, 403);
  assert.equal((await call(admin, "changeStatus", { action: "unfreeze", target: "demo-user-3" })).status, 200);
  assert.equal((await json(`${firestore}/posts/example-2`, { token: outsider })).status, 200);
  console.log("Teslim kodu, erişim kuralları, stok, tekrar eden sipariş ve hesap dondurma doğrulandı.");
}

run().catch(error => { console.error(error); process.exitCode = 1; });
