export function normalizeQuantity(value) {
  return Math.max(0, Math.trunc(value));
}
