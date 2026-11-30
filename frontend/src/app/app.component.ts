import { Component, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { AuthService } from './core/auth.service';

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [CommonModule, RouterOutlet, RouterLink, RouterLinkActive],
  template: `
    @if (auth.isLoggedIn()) {
      <div class="shell">
        <nav>
          <h1>Distributed Orders</h1>
          <div class="sub">CQRS &middot; Event Sourcing &middot; Kafka</div>

          <a routerLink="/" routerLinkActive="active" [routerLinkActiveOptions]="{ exact: true }">Overview</a>
          <a routerLink="/customers" routerLinkActive="active">Customers</a>
          <a routerLink="/products" routerLinkActive="active">Catalogue</a>
          <a routerLink="/orders" routerLinkActive="active">Orders</a>
          @if (auth.isAdmin()) {
            <a routerLink="/orders/new" routerLinkActive="active">Place order</a>
          }
          <a routerLink="/analytics" routerLinkActive="active">Live analytics</a>

          <div style="margin-top:26px" class="hint">
            signed in as<br>
            <strong>{{ auth.session()?.email }}</strong><br>
            {{ auth.roles().join(', ') }}
            <div style="margin-top:10px">
              <button (click)="auth.logout()">Sign out</button>
            </div>
          </div>
        </nav>
        <main><router-outlet /></main>
      </div>
    } @else {
      <router-outlet />
    }
  `
})
export class AppComponent {
  auth = inject(AuthService);
}
