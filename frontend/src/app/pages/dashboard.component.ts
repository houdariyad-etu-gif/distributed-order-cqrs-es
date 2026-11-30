import { Component, OnDestroy, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { Subscription, forkJoin } from 'rxjs';
import { ApiService } from '../core/api.service';
import { Order } from '../core/models';

@Component({
  selector: 'app-dashboard',
  standalone: true,
  imports: [CommonModule, RouterLink],
  template: `
    <div class="page-head">
      <h2>Overview</h2>
      <span class="hint">Every figure below is read from a projection, never from an aggregate</span>
    </div>

    <div class="grid cards">
      <div class="card"><div class="label">Customers</div><div class="value">{{ counts.customers }}</div></div>
      <div class="card"><div class="label">Products</div><div class="value">{{ counts.products }}</div></div>
      <div class="card"><div class="label">Out of stock</div><div class="value">{{ counts.outOfStock }}</div></div>
      <div class="card"><div class="label">Orders</div><div class="value">{{ counts.orders }}</div></div>
      <div class="card"><div class="label">Awaiting stock</div><div class="value">{{ counts.awaitingStock }}</div></div>
      <div class="card"><div class="label">Delivered revenue</div><div class="value">{{ counts.revenue | number:'1.2-2' }}</div></div>
    </div>

    @if (counts.awaitingStock > 0) {
      <div class="alert ok" style="margin-top:20px">
        {{ counts.awaitingStock }} order(s) are in CREATED, waiting on inventory replies from the
        saga. They leave this state on their own once StockReserved or StockReservationRejected
        arrives; if one sits here for minutes, the reply path is down.
      </div>
    }

    <h3 style="margin:26px 0 10px">Most recent orders</h3>
    <table>
      <thead>
        <tr><th>Id</th><th>Customer</th><th>Status</th><th class="right">Total</th><th>Date</th></tr>
      </thead>
      <tbody>
        @for (o of recent; track o.id) {
          <tr>
            <td><a class="mono" [routerLink]="['/orders', o.id]">{{ short(o.id) }}</a></td>
            <td>{{ o.customerName || o.customerId }}</td>
            <td><span class="pill" [ngClass]="o.status">{{ o.status }}</span></td>
            <td class="right">{{ o.totalAmount }}</td>
            <td class="muted">{{ o.orderDate | date:'dd MMM HH:mm' }}</td>
          </tr>
        } @empty {
          <tr><td colspan="5" class="muted">No order has been placed yet.</td></tr>
        }
      </tbody>
    </table>
  `
})
export class DashboardComponent implements OnInit, OnDestroy {
  private api = inject(ApiService);
  private timer: ReturnType<typeof setInterval> | null = null;
  private sub: Subscription | null = null;

  counts = { customers: 0, products: 0, outOfStock: 0, orders: 0, awaitingStock: 0, revenue: 0 };
  recent: Order[] = [];

  ngOnInit() {
    this.load();
    // Projections lag commands by design; polling shows that lag instead of hiding it.
    this.timer = setInterval(() => this.load(), 5000);
  }

  ngOnDestroy() {
    if (this.timer) clearInterval(this.timer);
    this.sub?.unsubscribe();
  }

  private load() {
    this.sub?.unsubscribe();
    this.sub = forkJoin({
      customers: this.api.customers(0, 1),
      inventory: this.api.inventorySummary(),
      stats: this.api.orderStats(),
      recent: this.api.orders()
    }).subscribe(({ customers, inventory, stats, recent }) => {
      this.counts = {
        customers: customers.totalElements,
        products: Number(inventory['products'] ?? 0),
        outOfStock: Number(inventory['outOfStock'] ?? 0),
        orders: Number(stats['total'] ?? 0),
        awaitingStock: Number(stats['awaitingStock'] ?? 0),
        revenue: Number(stats['revenueDelivered'] ?? 0)
      };
      this.recent = recent.content.slice(0, 8);
    });
  }

  short(id: string) {
    return id.length > 10 ? id.slice(0, 8) + '…' : id;
  }
}
