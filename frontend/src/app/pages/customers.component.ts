import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { Customer } from '../core/models';

@Component({
  selector: 'app-customers',
  standalone: true,
  imports: [CommonModule, FormsModule],
  template: `
    <div class="page-head">
      <h2>Customers</h2>
      <span class="hint">read from customer-events, so a new row appears a moment after submit</span>
    </div>

    @if (message()) { <div class="alert" [class.error]="failed()" [class.ok]="!failed()">{{ message() }}</div> }

    @if (auth.isAdmin()) {
      <div class="card" style="margin-bottom:20px">
        <div class="label" style="margin-bottom:10px">New customer</div>
        <div class="row">
          <input style="flex:2" placeholder="Full name" [(ngModel)]="draft.fullName">
          <input style="flex:2" placeholder="Email" [(ngModel)]="draft.email">
          <input style="flex:1" placeholder="Phone" [(ngModel)]="draft.phone">
          <input style="flex:3" placeholder="Address" [(ngModel)]="draft.address">
          <button class="primary" (click)="create()" [disabled]="!draft.fullName || !draft.email">Create</button>
        </div>
      </div>
    } @else {
      <p class="hint">Only ADMIN can create or deactivate customers; the gateway enforces it.</p>
    }

    <table>
      <thead>
        <tr><th>Name</th><th>Email</th><th>Phone</th><th>Address</th><th>Status</th><th></th></tr>
      </thead>
      <tbody>
        @for (c of rows(); track c.id) {
          <tr>
            <td>{{ c.fullName }}</td>
            <td class="mono">{{ c.email }}</td>
            <td>{{ c.phone }}</td>
            <td class="muted">{{ c.address }}</td>
            <td><span class="pill" [class.ACTIVATED]="c.active" [class.ABANDONED]="!c.active">
              {{ c.active ? 'ACTIVE' : 'INACTIVE' }}</span></td>
            <td class="right">
              @if (auth.isAdmin()) {
                <button (click)="toggle(c)">{{ c.active ? 'Deactivate' : 'Reactivate' }}</button>
              }
            </td>
          </tr>
        } @empty {
          <tr><td colspan="6" class="muted">Nothing here yet.</td></tr>
        }
      </tbody>
    </table>
  `
})
export class CustomersComponent implements OnInit {
  private api = inject(ApiService);
  auth = inject(AuthService);

  rows = signal<Customer[]>([]);
  message = signal('');
  failed = signal(false);

  draft: Partial<Customer> = { fullName: '', email: '', phone: '', address: '' };

  ngOnInit() { this.load(); }

  private load() {
    this.api.customers().subscribe(page => this.rows.set(page.content));
  }

  create() {
    this.api.createCustomer(this.draft).subscribe({
      next: () => {
        this.failed.set(false);
        this.message.set(`CreateCustomer command accepted for ${this.draft.fullName}.`);
        this.draft = { fullName: '', email: '', phone: '', address: '' };
        setTimeout(() => this.load(), 700);
      },
      error: e => {
        this.failed.set(true);
        this.message.set(`Rejected: ${e.error?.message ?? e.status}`);
      }
    });
  }

  toggle(c: Customer) {
    const call = c.active ? this.api.deactivateCustomer(c.id) : this.api.reactivateCustomer(c.id);
    call.subscribe({ next: () => setTimeout(() => this.load(), 700) });
  }
}
