export interface Product {
  id: string;
  name: string;
  priceInCents: number;
}

export interface OrderLine {
  product: Product;
  quantity: number;
}

export interface Order {
  id: string;
  lines: OrderLine[];
  discountPercent?: number;
  shippingInCents: number;
}
