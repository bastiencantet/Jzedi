import { strictEqual } from "node:assert";
import { test } from "node:test";

import { normalizeQuantity } from "./quantity.mjs";

test("rounds positive quantities down", () => {
  strictEqual(normalizeQuantity(3.9), 3);
});

test("clamps negative quantities to zero", () => {
  strictEqual(normalizeQuantity(-4), 0);
});
