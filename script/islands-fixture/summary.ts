import type { Order, OrderLine } from "./order";

function subtotal(line: OrderLine): number {
  return line.product.priceInCents * line.quantity;
}

export function summarize(order: Order) {
  const items = order.lines.reduce(
    (total, line) => total + subtotal(line),
    0,
  );

  const discount = Math.min(100, Math.max(0, order.discountPercent ?? 0));
  const savings = Math.round((items * discount) / 100);
  const shipping = items > 10000 ? 0 : order.shippingInCents;
  const total = items - savings + shipping;

  return {
    id: order.id,
    items,
    savings,
    shipping,
    total,
  };
}

export function formatPrice(cents: number, currency = "EUR") {
  const locale = "fr-FR";
  return new Intl.NumberFormat(locale, {
    style: "currency",
    currency,
  }).format(cents / 100);
}
