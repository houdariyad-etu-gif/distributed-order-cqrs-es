import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { Category, Product } from '../core/models';

@Component({
  selector: 'app-products',
  standalone: true,
  imports: [CommonModule, FormsModule],
  template: `
    <div class="page-head">
      <h2>Catalogue</h2>
      <span class="hint">available = stock held minus what the saga has already reserved</span>
    </div>

    <div class="row" style="margin-bottom:16px">
      <input style="max-width:260px" placeholder="Search by name" [(ngModel)]="query" (ngModelChange)="load()">
      <select style="max-width:220px" [(ngModel)]="category" (ngModelChange)="load()">
        <option value="">All categories</option>
        @for (c of categories(); track c.id) { <option [value]="c.id">{{ c.name }}</option> }
      </select>
    </div>

    @if (auth.isAdmin()) {
      <div class="card" style="margin-bottom:18px">
        <div class="label" style="margin-bottom:10px">New product</div>
        <div class="row">
          <input style="flex:2" placeholder="Name" [(ngModel)]="draft.name">
          <select style="flex:1" [(ngModel)]="draft.categoryId">
            <option value="">Category…</option>
            @for (c of categories(); track c.id) { <option [value]="c.id">{{ c.name }}</option> }
          </select>
          <input style="flex:1" type="number" placeholder="Price" [(ngModel)]="draft.price">
          <input style="flex:1" type="number" placeholder="Stock" [(ngModel)]="draft.quantityInStock">
          <button class="primary" (click)="create()" [disabled]="!draft.name || !draft.categoryId">Create</button>
        </div>
      </div>

      <div class="card" style="margin-bottom:18px">
        <div class="label" style="margin-bottom:10px">New category</div>
        <div class="row">
          <input style="flex:1" placeholder="Category name" [(ngModel)]="newCategory.name">
          <input style="flex:3" placeholder="Description" [(ngModel)]="newCategory.description">
          <button (click)="createCategory()" [disabled]="!newCategory.name">Add</button>
        </div>
      </div>
    }

    <table>
      <thead>
        <tr>
          <th>Product</th><th>Category</th><th class="right">Price</th>
          <th class="right">Stock</th><th class="right">Reserved</th><th class="right">Available</th>
          <th>State</th><th></th>
        </tr>
      </thead>
      <tbody>
        @for (p of rows(); track p.id) {
          <tr>
            <td>{{ p.name }}</td>
            <td class="muted">{{ p.categoryName }}</td>
            <td class="right">{{ p.price }}</td>
            <td class="right">{{ p.quantityInStock }}</td>
            <td class="right">{{ p.reservedQuantity }}</td>
            <td class="right"><strong>{{ p.availableQuantity }}</strong></td>
            <td><span class="pill" [ngClass]="p.state">{{ p.state }}</span></td>
            <td class="right">
              @if (auth.isAdmin()) {
                <button (click)="restock(p)">+10</button>
              }
            </td>
          </tr>
        } @empty {
          <tr><td colspan="8" class="muted">No products projected yet.</td></tr>
        }
      </tbody>
    </table>
  `
})
export class ProductsComponent implements OnInit {
  private api = inject(ApiService);
  auth = inject(AuthService);

  rows = signal<Product[]>([]);
  categories = signal<Category[]>([]);
  query = '';
  category = '';

  // Typed as the Partial the API already accepts: as a Record<string, any> every binding in
  // the template would be an index-signature access and strict templates reject it.
  draft: Partial<Product> = { name: '', categoryId: '', price: 0, quantityInStock: 0 };
  newCategory: Partial<Category> = { name: '', description: '' };

  ngOnInit() {
    this.api.categories().subscribe(c => this.categories.set(c));
    this.load();
  }

  load() {
    this.api.products(this.query || undefined, this.category || undefined)
      .subscribe(page => this.rows.set(page.content));
  }

  create() {
    this.api.createProduct(this.draft).subscribe(() => setTimeout(() => this.load(), 700));
    this.draft = { name: '', categoryId: '', price: 0, quantityInStock: 0 };
  }

  createCategory() {
    this.api.createCategory(this.newCategory).subscribe(() =>
      this.api.categories().subscribe(c => this.categories.set(c)));
    this.newCategory = { name: '', description: '' };
  }

  restock(p: Product) {
    this.api.restock(p.id, 10).subscribe(() => setTimeout(() => this.load(), 700));
  }
}
