import { HttpErrorResponse, HttpHandlerFn, HttpRequest } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, from, switchMap, throwError } from 'rxjs';
import { AuthService } from './auth.service';

const AUTH_CALLS = ['/api/auth/login', '/api/auth/refresh'];

/**
 * Attaches the bearer token and, on a 401, refreshes once and replays the request.
 *
 * Only a GET is replayed. A POST that comes back 401 is ambiguous: the gateway may have
 * rejected it before it reached the aggregate, or the aggregate may have applied it and only the
 * response was lost. Replaying would place an order twice, so a write simply surfaces the error
 * and leaves the retry to the operator.
 */
export function authInterceptor(req: HttpRequest<unknown>, next: HttpHandlerFn) {
  const auth = inject(AuthService);

  if (AUTH_CALLS.some(p => req.url.startsWith(p))) {
    return next(req);
  }

  const token = auth.accessToken;
  const request = token ? req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : req;

  return next(request).pipe(
    catchError((error: HttpErrorResponse) => {
      if (error.status !== 401 || req.method !== 'GET') {
        return throwError(() => error);
      }
      return from(auth.refresh()).pipe(
        switchMap(refreshed => {
          const fresh = auth.accessToken;
          if (!refreshed || !fresh) return throwError(() => error);
          return next(req.clone({ setHeaders: { Authorization: `Bearer ${fresh}` } }));
        })
      );
    })
  );
}
