import { Injectable, computed, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';

export interface Session {
  accessToken: string;
  refreshToken: string;
  email: string;
  roles: string[];
  expiresInSeconds: number;
}

/**
 * Keeps the session in memory only.
 *
 * localStorage would survive a page reload, and it would also survive being read by any script
 * that ever gets onto the page - which is exactly the trade a JWT-in-localStorage app accepts.
 * For this demo a reload means signing in again, and that is the honest cost of not storing it.
 */
@Injectable({ providedIn: 'root' })
export class AuthService {

  private readonly current = signal<Session | null>(null);
  private refreshInFlight: Promise<boolean> | null = null;

  readonly session = this.current.asReadonly();
  readonly isLoggedIn = computed(() => this.current() !== null);
  readonly roles = computed(() => this.current()?.roles ?? []);

  constructor(private http: HttpClient, private router: Router) {}

  get accessToken(): string | null {
    return this.current()?.accessToken ?? null;
  }

  isAdmin(): boolean {
    return (this.current()?.roles ?? []).includes('ADMIN');
  }

  async login(email: string, password: string): Promise<boolean> {
    try {
      const session = await firstValueFrom<Session>(
        this.http.post<Session>('/api/auth/login', { email, password }));
      this.current.set(session);
      await this.router.navigate(['/']);
      return true;
    } catch {
      return false;
    }
  }

  /**
   * Single-flight on purpose: a dashboard that fires six requests with an expired token must
   * exchange the refresh token once, not six times.
   */
  refresh(): Promise<boolean> {
    const token = this.current()?.refreshToken;
    if (!token) return Promise.resolve(false);
    if (this.refreshInFlight) return this.refreshInFlight;

    this.refreshInFlight = firstValueFrom<Session>(
      this.http.post<Session>('/api/auth/refresh', { refreshToken: token }))
      .then(session => { this.current.set(session); return true; })
      .catch(() => { this.logout(); return false; })
      .finally(() => { this.refreshInFlight = null; });

    return this.refreshInFlight;
  }

  logout(): void {
    this.current.set(null);
    this.router.navigate(['/login']);
  }
}
