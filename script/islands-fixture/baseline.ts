import type { Order, OrderLine } from "./order";

function subtotal(line: OrderLine): number {
  return line.product.priceInCents * line.quantity;
}

export function summarize(order: Order) {
  const items = order.lines.reduce(
    (total, line) => total + subtotal(line),
    0,
  );

  const discount = order.discountPercent ?? 0;
  const savings = Math.floor((items * discount) / 100);
  const shipping = order.shippingInCents;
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
  return new Intl.NumberFormat("fr-FR", {
    style: "currency",
    currency,
  }).format(cents / 100);
}
