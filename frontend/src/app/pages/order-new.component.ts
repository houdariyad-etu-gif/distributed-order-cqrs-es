import { Component, OnInit, inject, computed, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { Customer, NewOrderLine, Product } from '../core/models';

@Component({
  selector: 'app-order-new',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterLink],
  template: `
    <div class="page-head">
      <h2>Place an order</h2>
      <span class="hint">prices are frozen into the order at this moment</span>
    </div>

    @if (error()) { <div class="alert error">{{ error() }}</div> }

    <div class="card" style="margin-bottom:18px">
      <div class="row">
        <label style="flex:2">
          <span>Customer</span>
          <select [(ngModel)]="customerId">
            <option value="">Choose a customer…</option>
            @for (c of customers(); track c.id) {
              <option [value]="c.id">{{ c.fullName }} — {{ c.email }}</option>
            }
          </select>
        </label>
        <label style="flex:3">
          <span>Delivery address</span>
          <input [(ngModel)]="address" placeholder="Where should it go?">
        </label>
      </div>
    </div>

    <div class="card" style="margin-bottom:18px">
      <div class="label" style="margin-bottom:10px">Add a line</div>
      <div class="row">
        <select style="flex:3" [(ngModel)]="pickedId">
          <option value="">Choose an available product…</option>
          @for (p of sellable(); track p.id) {
            <option [value]="p.id">{{ p.name }} — {{ p.price }} ({{ p.availableQuantity }} free)</option>
          }
        </select>
        <input style="flex:1" type="number" min="1" [(ngModel)]="quantity">
        <button (click)="addLine()" [disabled]="!pickedId || quantity < 1">Add</button>
      </div>
    </div>

    @if (lines().length) {
      <table>
        <thead>
          <tr><th>Product</th><th class="right">Qty</th><th class="right">Unit</th>
              <th class="right">Disc %</th><th class="right">Total</th><th></th></tr>
        </thead>
        <tbody>
          @for (l of lines(); track l.orderLineId) {
            <tr>
              <td>{{ name(l.productId) }}</td>
              <td class="right">{{ l.quantity }}</td>
              <td class="right">{{ l.unitPrice }}</td>
              <td class="right">
                <input style="width:70px" type="number" [ngModel]="l.discount"
                       (ngModelChange)="setDiscount(l, $event)">
              </td>
              <td class="right">{{ total(l) }}</td>
              <td class="right"><button (click)="remove(l.orderLineId)">×</button></td>
            </tr>
          }
        </tbody>
      </table>

      <div class="row" style="margin-top:16px">
        <div class="card" style="flex:1">
          <div class="label">Order total</div>
          <div class="value">{{ grandTotal() }}</div>
        </div>
        <button class="primary" (click)="submit()"
                [disabled]="!customerId || !lines().length || sent()">
          {{ sent() ? 'Submitted' : 'Send PlaceOrder command' }}
        </button>
      </div>
    } @else {
      <p class="muted">No lines yet.</p>
    }

    @if (placedId()) {
      <div class="alert ok" style="margin-top:18px">
        Order <span class="mono">{{ placedId() }}</span> accepted. It starts in CREATED and moves
        once inventory answers —
        <a [routerLink]="['/orders', placedId()]">open it</a>.
      </div>
    }
  `
})
export class OrderNewComponent implements OnInit {
  private api = inject(ApiService);
  private router = inject(Router);

  customers = signal<Customer[]>([]);
  products = signal<Product[]>([]);
  lines = signal<NewOrderLine[]>([]);

  customerId = '';
  address = '';
  pickedId = '';
  quantity = 1;

  sent = signal(false);
  error = signal('');
  placedId = signal('');

  sellable = computed(() => this.products().filter(p => p.availableQuantity > 0));
  grandTotal = computed(() =>
    this.lines().reduce((sum, l) => sum + this.value(l), 0).toFixed(2));

  ngOnInit() {
    this.api.customers().subscribe(p => this.customers.set(p.content.filter(c => c.active)));
    this.api.products().subscribe(p => this.products.set(p.content));
  }

  addLine() {
    const product = this.products().find(p => p.id === this.pickedId);
    if (!product) return;

    this.lines.update(list => [...list, {
      orderLineId: crypto.randomUUID(),
      productId: product.id,
      quantity: this.quantity,
      unitPrice: product.price,
      discount: 0
    }]);
    this.pickedId = '';
    this.quantity = 1;
  }

  remove(id: string) {
    this.lines.update(list => list.filter(l => l.orderLineId !== id));
  }

  name(productId: string) {
    return this.products().find(p => p.id === productId)?.name ?? productId;
  }

  value(line: NewOrderLine): number {
    const discount = Number(line.discount) || 0;
    return line.quantity * Number(line.unitPrice) * (1 - discount / 100);
  }

  total(line: NewOrderLine) {
    return this.value(line).toFixed(2);
  }

  /** Rebuilt rather than mutated: a signal only recomputes when its reference changes. */
  setDiscount(line: NewOrderLine, discount: number) {
    this.lines.update(list => list.map(l =>
      l.orderLineId === line.orderLineId ? { ...l, discount: Number(discount) || 0 } : l));
  }

  submit() {
    this.sent.set(true);
    this.error.set('');
    this.api.placeOrder(this.customerId, this.address, this.lines()).subscribe({
      next: (response: any) => {
        this.placedId.set(response?.orderId ?? '');
        setTimeout(() => this.router.navigate(['/orders', response?.orderId]), 1500);
      },
      error: e => {
        this.sent.set(false);
        this.error.set(`Rejected: ${e.error?.message ?? e.status}`);
      }
    });
  }
}
