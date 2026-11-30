import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { Order } from '../core/models';

const STATUSES = ['', 'CREATED', 'ACTIVATED', 'IN_PREPARATION', 'SHIPPED', 'DELIVERED', 'ABANDONED'];

@Component({
  selector: 'app-orders',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterLink],
  template: `
    <div class="page-head">
      <h2>Orders</h2>
      <select style="max-width:200px" [(ngModel)]="status" (ngModelChange)="load()">
        @for (s of statuses; track s) { <option [value]="s">{{ s || 'All statuses' }}</option> }
      </select>
    </div>

    <table>
      <thead>
        <tr><th>Id</th><th>Customer</th><th class="right">Lines</th><th class="right">Total</th>
            <th>Status</th><th>Placed</th><th></th></tr>
      </thead>
      <tbody>
        @for (o of rows(); track o.id) {
          <tr>
            <td><a class="mono" [routerLink]="['/orders', o.id]">{{ o.id.slice(0, 8) }}…</a></td>
            <td>{{ o.customerName || 'unknown customer' }}</td>
            <td class="right">{{ o.lineCount }}</td>
            <td class="right">{{ o.totalAmount }}</td>
            <td>
              <span class="pill" [ngClass]="o.status">{{ o.status }}</span>
              @if (o.waitingForStock) { <span class="hint"> waiting…</span> }
            </td>
            <td class="muted">{{ o.orderDate | date:'dd MMM HH:mm' }}</td>
            <td class="right"><a [routerLink]="['/orders', o.id]">open</a></td>
          </tr>
        } @empty {
          <tr><td colspan="7" class="muted">No orders match.</td></tr>
        }
      </tbody>
    </table>

    <p class="hint" style="margin-top:14px">
      {{ total }} order(s) in the projection. An order showing CREATED for a long time means the
      saga never received inventory's answer.
    </p>
  `
})
export class OrdersComponent implements OnInit {
  private api = inject(ApiService);

  statuses = STATUSES;
  status = '';
  rows = signal<Order[]>([]);
  total = 0;

  ngOnInit() { this.load(); }

  load() {
    this.api.orders(this.status || undefined).subscribe(page => {
      this.rows.set(page.content);
      this.total = page.totalElements;
    });
  }
}
