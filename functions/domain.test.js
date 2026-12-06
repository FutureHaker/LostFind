const test = require("node:test");
const assert = require("node:assert/strict");
const { orderLine, returnCode, mayComplete } = require("./domain");

test("checkout uses the current catalog price and preserves the product name", () => {
  assert.deepEqual(orderLine("bag", { name: "Çanta", price: 1250, stock: 4, available: true }, 2),
    { item: "bag", name: "Çanta", price: 1250, quantity: 2, total: 2500 });
});

test("checkout rejects insufficient stock and inactive products", () => {
  const item = { name: "Çanta", price: 1250, stock: 1, available: true };
  assert.throws(() => orderLine("bag", item, 2), /stock/);
  assert.throws(() => orderLine("bag", { ...item, available: false }, 1), /stock/);
});

test("claim completes once and only with the right code", () => {
  const code = returnCode();
  assert.match(code, /^\d{6}$/);
  assert.equal(mayComplete("APPROVED", code, code), true);
  assert.equal(mayComplete("APPROVED", code, "wrong"), false);
  assert.equal(mayComplete("RETURNED", code, code), false);
});
