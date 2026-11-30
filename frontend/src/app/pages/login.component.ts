import { Component, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { AuthService } from '../core/auth.service';

@Component({
  selector: 'app-login',
  standalone: true,
  imports: [CommonModule, FormsModule],
  template: `
    <div class="login-wrap">
      <form class="login-box" (ngSubmit)="submit()">
        <h2 style="margin:0 0 4px">Sign in</h2>
        <p class="hint" style="margin:0 0 20px">
          Tokens come from auth-service; the gateway validates them.
        </p>

        @if (failed()) {
          <div class="alert error">Invalid email or password.</div>
        }

        <label>
          <span>Email</span>
          <input name="email" [(ngModel)]="email" autocomplete="username" required>
        </label>
        <label>
          <span>Password</span>
          <input name="password" type="password" [(ngModel)]="password" autocomplete="current-password" required>
        </label>

        <button class="primary" type="submit" [disabled]="busy()">
          {{ busy() ? 'Signing in...' : 'Sign in' }}
        </button>

        <p class="hint" style="margin-top:18px">
          demo accounts: admin&#64;dos.ma / admin123 &middot; customer&#64;dos.ma / customer123
        </p>
      </form>
    </div>
  `
})
export class LoginComponent {
  private auth = inject(AuthService);
  private router = inject(Router);

  email = 'admin@dos.ma';
  password = 'admin123';
  busy = signal(false);
  failed = signal(false);

  async submit() {
    this.busy.set(true);
    this.failed.set(false);
    const ok = await this.auth.login(this.email, this.password);
    this.busy.set(false);
    this.failed.set(!ok);
    if (ok) await this.router.navigate(['/']);
  }
}
