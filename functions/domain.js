const { randomInt } = require("node:crypto");

function orderLine(id, item, quantity) {
  if (!item?.available || !Number.isInteger(quantity) || quantity < 1 ||
      quantity > 100 || item.stock < quantity || !Number.isInteger(item.price) || item.price < 1) {
    throw new Error("stock");
  }
  return { item: id, name: item.name, price: item.price, quantity, total: item.price * quantity };
}

function returnCode() {
  return String(randomInt(100000, 1000000));
}

function mayComplete(status, code, candidate) {
  return status === "APPROVED" && /^\d{6}$/.test(candidate) && candidate === code;
}

module.exports = { orderLine, returnCode, mayComplete };
