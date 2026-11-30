export interface Page<T> {
  content: T[];
  totalElements: number;
  number: number;
  size: number;
  totalPages: number;
}

export interface Customer {
  id: string;
  fullName: string;
  address: string;
  email: string;
  phone: string;
  active: boolean;
  createdAt: string;
}

export interface Category {
  id: string;
  name: string;
  description: string;
}

export interface Product {
  id: string;
  name: string;
  categoryId: string;
  categoryName: string;
  price: number;
  quantityInStock: number;
  reservedQuantity: number;
  availableQuantity: number;
  state: string;
}

export interface OrderLine {
  id: string;
  orderId: string;
  productId: string;
  productName: string;
  quantity: number;
  unitPrice: number;
  discount: number;
  lineTotal: number;
}

export interface Order {
  id: string;
  customerId: string;
  customerName: string;
  deliveryAddress: string;
  orderDate: string;
  deliveryDate: string;
  deliveredAt: string | null;
  totalAmount: number;
  lineCount: number;
  status: string;
  failureReason: string | null;
  waitingForStock: boolean;
}

export interface OrderDetail {
  order: Order;
  lines: OrderLine[];
  computedTotal: number;
}

export interface NewOrderLine {
  orderLineId: string;
  productId: string;
  quantity: number;
  unitPrice: number;
  discount: number;
}

export interface OrderWindowRow {
  windowStart: string;
  windowEnd: string;
  orderCount: number;
  totalAmount: number;
}
