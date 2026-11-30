import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { Category, Customer, NewOrderLine, Order, OrderDetail, OrderWindowRow, Page, Product } from './models';

/**
 * Every call goes through the gateway, never straight to a service.
 *
 * That is not decoration: the gateway is where the token is validated and where writes are
 * restricted to ADMIN. A frontend that talked to ports directly would bypass both, and the
 * authorization rules would exist only on paper.
 */
@Injectable({ providedIn: 'root' })
export class ApiService {

  private http = inject(HttpClient);

  // ---- customers -----------------------------------------------------------
  customers(page = 0, size = 50): Observable<Page<Customer>> {
    return this.http.get<Page<Customer>>('/api/customers', {
      params: new HttpParams().set('page', page).set('size', size)
    });
  }

  createCustomer(body: Partial<Customer>): Observable<unknown> {
    return this.http.post('/api/commands/customers', body);
  }

  deactivateCustomer(id: string): Observable<unknown> {
    return this.http.post(`/api/commands/customers/${id}/deactivate`, { reason: 'DEACTIVATED_FROM_UI' });
  }

  reactivateCustomer(id: string): Observable<unknown> {
    return this.http.post(`/api/commands/customers/${id}/reactivate`, {});
  }

  // ---- catalogue -----------------------------------------------------------
  products(q?: string, categoryId?: string): Observable<Page<Product>> {
    let params = new HttpParams().set('size', 100);
    if (q) params = params.set('q', q);
    if (categoryId) params = params.set('categoryId', categoryId);
    return this.http.get<Page<Product>>('/api/products', { params });
  }

  categories(): Observable<Category[]> {
    return this.http.get<Category[]>('/api/categories');
  }

  inventorySummary(): Observable<Record<string, number>> {
    return this.http.get<Record<string, number>>('/api/inventory/summary');
  }

  createCategory(body: Partial<Category>): Observable<unknown> {
    return this.http.post('/api/commands/inventory/categories', body);
  }

  createProduct(body: Partial<Product>): Observable<unknown> {
    return this.http.post('/api/commands/inventory/products', body);
  }

  /** addedQuantity is a delta: the aggregate rejects an absolute overwrite of stock. */
  restock(id: string, addedQuantity: number): Observable<unknown> {
    return this.http.put(`/api/commands/inventory/products/${id}/stock`, { addedQuantity });
  }

  // ---- orders --------------------------------------------------------------
  orders(status?: string, page = 0): Observable<Page<Order>> {
    let params = new HttpParams().set('page', page).set('size', 25);
    if (status) params = params.set('status', status);
    return this.http.get<Page<Order>>('/api/orders', { params });
  }

  order(id: string): Observable<OrderDetail> {
    return this.http.get<OrderDetail>(`/api/orders/${id}`);
  }

  orderStats(): Observable<Record<string, unknown>> {
    return this.http.get<Record<string, unknown>>('/api/orders/stats');
  }

  /** Returns 202: the reservation round trip with inventory is asynchronous. */
  placeOrder(customerId: string, deliveryAddress: string, lines: NewOrderLine[]): Observable<unknown> {
    return this.http.post('/api/commands/orders', { customerId, deliveryAddress, lines });
  }

  toPreparation(id: string): Observable<unknown> {
    return this.http.post(`/api/commands/orders/${id}/preparation`, {});
  }

  ship(id: string): Observable<unknown> {
    return this.http.post(`/api/commands/orders/${id}/shipment`, {});
  }

  deliver(id: string): Observable<unknown> {
    return this.http.post(`/api/commands/orders/${id}/delivery`, {});
  }

  abandon(id: string): Observable<unknown> {
    return this.http.post(`/api/commands/orders/${id}/abandon`, { reason: 'CANCELLED_FROM_UI' });
  }

  // ---- analytics -----------------------------------------------------------
  analyticsStream(limit = 30): Observable<{ windowSeconds: number; current: OrderWindowRow | null; closed: OrderWindowRow[] }> {
    return this.http.get<{ windowSeconds: number; current: OrderWindowRow | null; closed: OrderWindowRow[] }>(
      '/api/analytics/stream', { params: new HttpParams().set('limit', limit) });
  }

  analyticsSummary(): Observable<Record<string, unknown>> {
    return this.http.get<Record<string, unknown>>('/api/analytics/summary');
  }
}
