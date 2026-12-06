import { Injectable, inject, signal } from '@angular/core';
import { HttpClient, HttpErrorResponse, HttpInterceptorFn, HttpParams } from '@angular/common/http';
import { catchError, map, of, switchMap, tap, throwError } from 'rxjs';

export interface CurrentUser { id: number; email: string; createdAt: string; }
interface CsrfDetails { token: string; headerName: string; }

@Injectable({ providedIn: 'root' })
class CsrfState { value: CsrfDetails | null = null; }

export const csrfInterceptor: HttpInterceptorFn = (request, next) => {
  const csrf = inject(CsrfState).value;
  if (csrf && request.url.startsWith('/api/') && !['GET', 'HEAD', 'OPTIONS'].includes(request.method)) {
    return next(request.clone({ setHeaders: { [csrf.headerName]: csrf.token } }));
  }
  return next(request);
};

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly csrf = inject(CsrfState);
  readonly user = signal<CurrentUser | null>(null);

  private refreshCsrf() {
    return this.http.get<CsrfDetails>('/api/auth/csrf').pipe(tap(value => this.csrf.value = value));
  }

  initialize() {
    return this.refreshCsrf().pipe(
      switchMap(() => this.http.get<CurrentUser>('/api/auth/me')),
      catchError((error: HttpErrorResponse) => error.status === 401 ? of(null) : throwError(() => error)),
      tap(user => this.user.set(user)),
    );
  }

  signup(email: string, password: string) {
    return this.http.post<CurrentUser>('/api/auth/signup', { email: email.trim(), password });
  }

  login(email: string, password: string) {
    const body = new HttpParams().set('email', email.trim()).set('password', password);
    return this.http.post<CurrentUser>('/api/auth/login', body).pipe(
      switchMap(user => this.refreshCsrf().pipe(map(() => user))),
      tap(user => this.user.set(user)),
    );
  }

  logout() {
    return this.http.post<void>('/api/auth/logout', {}).pipe(
      tap(() => { this.user.set(null); this.csrf.value = null; }),
      switchMap(() => this.refreshCsrf()),
    );
  }
}
