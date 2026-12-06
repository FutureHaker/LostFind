const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");
const { orderLine, returnCode, mayComplete } = require("./domain");

initializeApp();
const db = getFirestore();
const auth = getAuth();
const options = { region: "us-central1" };
const fail = (code, message) => { throw new HttpsError(code, message); };
const ref = (collection, id) => db.collection(collection).doc(id);
const now = () => FieldValue.serverTimestamp();

function key(value) {
  if (typeof value !== "string" || !/^[A-Za-z0-9_-]{1,150}$/.test(value)) {
    fail("invalid-argument", "invalid-id");
  }
  return value;
}

function text(value, limit) {
  const result = typeof value === "string" ? value.trim() : "";
  if (!result || result.length > limit) fail("invalid-argument", "invalid-text");
  return result;
}

async function account(req, allowInactive = false) {
  if (!req.auth) fail("unauthenticated", "login-required");
  const uid = req.auth.uid;
  const data = (await ref("users", uid).get()).data();
  if (!data || (!allowInactive && data.status !== "ACTIVE")) {
    fail("permission-denied", "account-inactive");
  }
  return { ...data, uid };
}

exports.changeStatus = onCall(options, async req => {
  const user = await account(req, true);
  const target = req.data.target ? key(req.data.target) : user.uid;
  const targetRef = ref("users", target);
  const action = req.data.action;
  await db.runTransaction(async tx => {
    const current = (await tx.get(targetRef)).data();
    if (!current) fail("not-found", "user-not-found");
    if (target === user.uid && action === "pause" && current.status === "ACTIVE") {
      tx.update(targetRef, { status: "PAUSED" });
    } else if (target === user.uid && action === "resume" && current.status === "PAUSED") {
      tx.update(targetRef, { status: "ACTIVE" });
    } else if (target !== user.uid && user.role === "ADMIN" && user.status === "ACTIVE" &&
               current.role !== "ADMIN" && ["freeze", "unfreeze"].includes(action)) {
      if (action === "freeze" && ["ACTIVE", "PAUSED"].includes(current.status)) {
        tx.update(targetRef, { status: "FROZEN", previousStatus: current.status });
      } else if (action === "unfreeze" && current.status === "FROZEN") {
        tx.update(targetRef, {
          status: current.previousStatus === "PAUSED" ? "PAUSED" : "ACTIVE",
          previousStatus: FieldValue.delete()
        });
      } else {
        fail("failed-precondition", "invalid-status");
      }
    } else {
      fail("permission-denied", "invalid-status");
    }
  });
  return { ok: true };
});

exports.manageUser = onCall(options, async req => {
  const admin = await account(req);
  if (admin.role !== "ADMIN") fail("permission-denied", "admin-required");
  const uid = key(req.data.target);
  const userRef = ref("users", uid);
  const user = (await userRef.get()).data();
  if (!user || user.role === "ADMIN") fail("permission-denied", "protected-account");

  if (req.data.action === "delete") {
    // Önce yazma yetkisini kaldır, ardından kimlik kaydını sil.
    const block = db.batch();
    block.update(userRef, { status: "DELETING", name: "Silinmiş hesap", email: "" });
    block.set(ref("removedAccounts", uid), { removed: now() });
    await block.commit();
    try {
      await auth.deleteUser(uid);
    } catch (error) {
      if (error.code !== "auth/user-not-found") throw error;
    }
    await userRef.delete();
  } else if (req.data.action === "edit" && user.status !== "DELETING") {
    const name = text(req.data.name, 100);
    const email = text(req.data.email, 160);
    await auth.updateUser(uid, { displayName: name, email, ...(email !== user.email ? { emailVerified: false } : {}) });
    await userRef.update({ name, email });
  } else {
    fail("invalid-argument", "invalid-action");
  }
  return { ok: true };
});

exports.checkout = onCall(options, async req => {
  const buyer = await account(req);
  const items = req.data.items;
  const requestId = key(req.data.requestId);
  if (!Array.isArray(items) || items.length < 1 || items.length > 30) fail("invalid-argument", "empty-cart");
  const ids = items.map(row => key(row.id));
  if (new Set(ids).size !== ids.length) fail("invalid-argument", "duplicate-product");
  const order = ref("orders", buyer.uid + "_" + requestId);

  await db.runTransaction(async tx => {
    // İstek yeniden gelirse aynı sipariş numarası ikinci kez stok düşürmez.
    if ((await tx.get(order)).exists) return;
    const products = ids.map(id => ref("products", id));
    const docs = await tx.getAll(...products);
    const lines = docs.map((doc, i) => {
      if (doc.data()?.price !== items[i].expectedPrice) fail("failed-precondition", "price-changed");
      try {
        return orderLine(doc.id, doc.data(), items[i].quantity);
      } catch {
        fail("failed-precondition", "stock");
      }
    });
    docs.forEach((doc, i) => {
      const remaining = doc.get("stock") - lines[i].quantity;
      tx.update(products[i], { stock: remaining, available: remaining > 0 });
    });
    tx.create(order, { buyer: buyer.uid, buyerName: buyer.name, lines,
      total: lines.reduce((sum, line) => sum + line.total, 0), status: "PENDING", created: now() });
  });
  return { id: order.id };
});

exports.claimItem = onCall(options, async req => {
  const user = await account(req);
  const post = ref("posts", key(req.data.post));
  const proof = text(req.data.proof, 600);
  const claim = ref("claims", post.id + "_" + user.uid);
  await db.runTransaction(async tx => {
    const data = (await tx.get(post)).data();
    if (!data || data.type !== "FOUND" || data.owner === user.uid ||
        data.status !== "OPEN" || data.claim) fail("failed-precondition", "claim-closed");
    if ((await tx.get(claim)).exists) fail("already-exists", "claim-exists");
    tx.create(claim, { post: post.id, title: data.title, finder: data.owner,
      claimant: user.uid, claimantName: user.name, proof, status: "PENDING", created: now() });
  });
  return { id: claim.id };
});

exports.reviewClaim = onCall(options, async req => {
  const user = await account(req);
  const claim = ref("claims", key(req.data.id));
  const action = req.data.action;
  const result = await db.runTransaction(async tx => {
    const data = (await tx.get(claim)).data();
    if (!data || data.finder !== user.uid) fail("permission-denied", "not-finder");
    const post = ref("posts", data.post);
    const advert = (await tx.get(post)).data();
    if (!advert || advert.status !== "OPEN") fail("failed-precondition", "claim-closed");
    const codeRef = ref("handoffCodes", claim.id);

    if (action === "approve" && data.status === "PENDING" && !advert.claim) {
      // Yalnızca talep sahibi teslim kodunu okuyabilir.
      tx.create(codeRef, { claimant: data.claimant, code: returnCode(), attempts: 0 });
      tx.update(claim, { status: "APPROVED" });
      tx.update(post, { claim: claim.id });
      tx.set(ref("chats", claim.id), {
        post: data.post, title: data.title, members: [data.finder, data.claimant], created: now()
      });
    } else if (action === "reject" && data.status === "PENDING") {
      tx.update(claim, { status: "REJECTED" });
    } else if (action === "cancel" && data.status === "APPROVED" && advert.claim === claim.id) {
      tx.delete(codeRef);
      tx.update(claim, { status: "REJECTED" });
      tx.update(post, { claim: "" });
      tx.update(ref("chats", claim.id), { closed: true });
    } else if (action === "finish" && data.status === "APPROVED" && advert.claim === claim.id) {
      const code = (await tx.get(codeRef)).data();
      if (!code || code.attempts >= 5) fail("failed-precondition", "code-locked");
      if (!mayComplete(data.status, code.code, req.data.code)) {
        tx.update(codeRef, { attempts: code.attempts + 1 });
        return false;
      }
      tx.delete(codeRef);
      tx.update(claim, { status: "RETURNED" });
      tx.update(post, { status: "RETURNED" });
      tx.update(ref("chats", claim.id), { closed: true });
    } else {
      fail("failed-precondition", "invalid-status");
    }
    return true;
  });
  if (!result) fail("failed-precondition", "wrong-code");
  return { ok: true };
});

exports.openChat = onCall(options, async req => {
  const user = await account(req);
  const post = ref("posts", key(req.data.post));
  const data = (await post.get()).data();
  if (!data || data.owner === user.uid || data.status !== "OPEN" || data.type !== "LOST") {
    fail("failed-precondition", "chat-unavailable");
  }
  const chat = ref("chats", "lost_" + post.id + "_" + user.uid);
  await db.runTransaction(async tx => {
    if (!(await tx.get(chat)).exists) tx.create(chat, {
      post: post.id, title: data.title, members: [data.owner, user.uid], created: now()
    });
  });
  return { id: chat.id };
});
