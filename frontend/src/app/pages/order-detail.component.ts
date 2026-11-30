import { Component, OnDestroy, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { OrderDetail } from '../core/models';

@Component({
  selector: 'app-order-detail',
  standalone: true,
  imports: [CommonModule, RouterLink],
  template: `
    @if (detail(); as d) {
      <div class="page-head">
        <h2>Order <span class="mono">{{ d.order.id }}</span></h2>
        <a routerLink="/orders" class="hint">back to list</a>
      </div>

      @if (d.order.failureReason) {
        <div class="alert error">Abandoned: {{ d.order.failureReason }}</div>
      }

      <div class="grid cards">
        <div class="card"><div class="label">Status</div>
          <div><span class="pill" [ngClass]="d.order.status">{{ d.order.status }}</span></div></div>
        <div class="card"><div class="label">Customer</div>
          <div class="value" style="font-size:15px">{{ d.order.customerName || d.order.customerId }}</div></div>
        <div class="card"><div class="label">Total</div><div class="value">{{ d.order.totalAmount }}</div></div>
        <div class="card"><div class="label">Placed</div>
          <div class="value" style="font-size:15px">{{ d.order.orderDate | date:'dd MMM HH:mm' }}</div></div>
        <div class="card"><div class="label">Expected delivery</div>
          <div class="value" style="font-size:15px">{{ d.order.deliveryDate | date:'dd MMM yyyy' }}</div></div>
      </div>

      <h3 style="margin:24px 0 10px">Lines</h3>
      <table>
        <thead>
          <tr><th>Product</th><th class="right">Qty</th><th class="right">Unit</th>
              <th class="right">Discount %</th><th class="right">Total</th></tr>
        </thead>
        <tbody>
          @for (l of d.lines; track l.id) {
            <tr>
              <td>{{ l.productName || l.productId }}</td>
              <td class="right">{{ l.quantity }}</td>
              <td class="right">{{ l.unitPrice }}</td>
              <td class="right">{{ l.discount }}</td>
              <td class="right">{{ l.lineTotal }}</td>
            </tr>
          }
        </tbody>
      </table>

      @if (d.lines.length && d.computedTotal !== d.order.totalAmount) {
        <p class="hint" style="margin-top:8px">
          The lines sum to {{ d.computedTotal }} while the header says {{ d.order.totalAmount }}.
          Both are projections of the same log, so a gap here means the projection is mid-update.
        </p>
      }

      @if (auth.isAdmin()) {
        <h3 style="margin:24px 0 10px">Transitions</h3>
        <div class="row">
          @if (d.order.status === 'ACTIVATED') {
            <button (click)="run('preparation')">Start preparation</button>
          }
          @if (d.order.status === 'IN_PREPARATION') {
            <button (click)="run('shipment')">Ship</button>
          }
          @if (d.order.status === 'SHIPPED') {
            <button (click)="run('delivery')">Mark delivered</button>
          }
          @if (d.order.status === 'CREATED' || d.order.status === 'ACTIVATED') {
            <button (click)="run('abandon')">Abandon</button>
          }
        </div>
      }

      @if (note()) { <p class="hint" style="margin-top:12px">{{ note() }}</p> }
    } @else {
      <p class="muted">Loading…</p>
    }
  `
})
export class OrderDetailComponent implements OnInit, OnDestroy {
  private api = inject(ApiService);
  private route = inject(ActivatedRoute);
  auth = inject(AuthService);

  detail = signal<OrderDetail | null>(null);
  note = signal('');
  private timer: ReturnType<typeof setInterval> | null = null;
  private id = '';

  ngOnInit() {
    this.route.paramMap.subscribe(p => {
      this.id = p.get('id') ?? '';
      this.refresh();
    });
    // CREATED resolves on its own when the saga's replies land, so the page polls
    // rather than pretending a command is a synchronous update.
    this.timer = setInterval(() => {
      if (this.detail()?.order.status === 'CREATED') this.refresh();
    }, 2000);
  }

  ngOnDestroy() {
    if (this.timer) clearInterval(this.timer);
  }

  private refresh() {
    if (!this.id) return;
    this.api.order(this.id).subscribe({
      next: d => this.detail.set(d),
      error: () => this.note.set('Order not found in the projection yet.')
    });
  }

  run(action: 'preparation' | 'shipment' | 'delivery' | 'abandon') {
    const call: Observable<unknown> =
      action === 'preparation' ? this.api.toPreparation(this.id) :
      action === 'shipment'    ? this.api.ship(this.id) :
      action === 'delivery'    ? this.api.deliver(this.id) :
                                 this.api.abandon(this.id);

    call.subscribe({
      next: () => {
        this.note.set('Command accepted; the projection updates shortly.');
        setTimeout(() => this.refresh(), 900);
      },
      error: e => this.note.set(`Rejected: ${e.error?.message ?? e.status}`)
    });
  }
}
