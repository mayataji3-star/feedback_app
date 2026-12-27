import { Injectable, inject, signal } from '@angular/core';
import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { catchError, map, of, switchMap, tap, throwError } from 'rxjs';

export interface InvitationPreview { cafeName: string; email: string; expiresAt: string; existingAccount: boolean; }
export interface CurrentUser { id: number; email: string; createdAt: string; }
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  readonly user = signal<CurrentUser | null>(null);
  readonly ready = signal(false);
  readonly connectionError = signal('');
  readonly notice = signal('');
  readonly suggestedEmail = signal('');

  private refreshCsrf() {
    // The response sets XSRF-TOKEN. Angular's built-in interceptor reads it.
    return this.http.get<void>('/api/auth/csrf');
  }

  initialize() {
    this.ready.set(false);
    this.connectionError.set('');
    return this.refreshCsrf().pipe(
      switchMap(() => this.http.get<CurrentUser>('/api/auth/me')),
      catchError((error: HttpErrorResponse) => error.status === 401 ? of(null) : throwError(() => error)),
      tap({
        next: user => { this.user.set(user); this.ready.set(true); },
        error: () => {
          this.user.set(null);
          this.connectionError.set('Could not connect. Check that the backend and database are running, then try again.');
        },
      }),
    );
  }

  signup(email: string, password: string, cafeName: string, invitationToken: string | null = null) {
    return this.http.post<CurrentUser>('/api/auth/signup', invitationToken !== null
      ? {email: email.trim(), password, invitationToken}
      : {email: email.trim(), password, cafeName: cafeName.trim()});
  }

  previewInvitation(token: string) {
    return this.http.post<InvitationPreview>('/api/auth/invitation', {token});
  }

  acceptInvitation(token: string) {
    return this.http.post<void>('/api/invitations/accept', {token});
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
      tap(() => this.user.set(null)),
      switchMap(() => this.refreshCsrf()),
    );
  }
}
