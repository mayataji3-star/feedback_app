import { Component, inject, signal, DestroyRef } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink, ActivatedRoute } from '@angular/router';
import { catchError, of, switchMap } from 'rxjs';
import { AuthService, InvitationPreview } from './auth';

@Component({ selector: 'app-signup-page', imports: [FormsModule, RouterLink], templateUrl: './signup.page.html' })
export class SignupPage {
  readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);
  readonly busy = signal(false);
  readonly error = signal('');
  readonly checkingInvite = signal(false);
  readonly invitation = signal<InvitationPreview | null>(null);
  invitationToken: string | null = null;
  cafeName = '';
  email = '';
  password = '';

  constructor() {
    this.route.fragment.pipe(
      switchMap(fragment => {
        this.error.set(''); this.invitation.set(null); this.password = '';
        const parts = new URLSearchParams(fragment || '');
        this.invitationToken = parts.has('invite') ? parts.get('invite')! : null;
        this.checkingInvite.set(this.invitationToken !== null);
        if (this.invitationToken === null) return of(null);
        return this.auth.previewInvitation(this.invitationToken).pipe(catchError((response: HttpErrorResponse) => {
          this.error.set(response.error?.message || 'Could not check the invitation. Try again.');
          return of(null);
        }));
      }), takeUntilDestroyed(this.destroyRef),
    ).subscribe(invitation => {
      this.checkingInvite.set(false); this.invitation.set(invitation);
      if (invitation) this.email = invitation.email;
    });
  }
  accept(): void {
    if (this.busy() || !this.invitationToken || !this.invitation() || !this.auth.user()) return;
    this.busy.set(true); this.error.set('');
    this.auth.acceptInvitation(this.invitationToken).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => { void this.router.navigateByUrl('/feedback', {replaceUrl: true}).finally(() => this.busy.set(false)); },
      error: (response: HttpErrorResponse) => {
        this.busy.set(false);
        this.error.set(response.error?.message || 'Could not accept the invitation. Please try again.');
      },
    });
  }
  signOut(): void {
    if (this.busy()) return;
    this.busy.set(true); this.error.set('');
    this.auth.logout().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => this.busy.set(false),
      error: () => { this.busy.set(false); this.error.set('Could not log out. Please try again.'); },
    });
  }
  submit(): void {
    if (this.busy() || !this.auth.ready() || this.checkingInvite() || this.auth.user() || this.invitation()?.existingAccount) return;
    if (this.invitationToken !== null && !this.invitation()) return;
    this.error.set('');
    if ((this.invitationToken === null && (!this.cafeName.trim() || this.cafeName.trim().length > 120))
        || !this.email.trim() || Array.from(this.password).length < 12) {
      this.error.set('Enter the required details and a password with at least 12 characters.'); return;
    }
    this.busy.set(true);
    this.auth.signup(this.email, this.password, this.cafeName, this.invitationToken)
      .pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
        next: user => {
          this.password = '';
          this.auth.suggestedEmail.set(user.email);
          this.auth.notice.set(this.invitationToken !== null
            ? 'You joined the cafe as a member. Log in with your email and password.'
            : 'Your cafe and owner account were created. Log in with your email and password.');
          void this.router.navigateByUrl('/login', {replaceUrl: true}).finally(() => this.busy.set(false));
        },
        error: (response: HttpErrorResponse) => {
          this.password = ''; this.busy.set(false);
          this.error.set(response.error?.message || 'Could not create the account. Please try again.');
        },
      });
  }
  retry(): void {
    if (this.invitationToken !== null && this.auth.ready()) {
      this.checkingInvite.set(true); this.error.set('');
      this.auth.previewInvitation(this.invitationToken).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
        next: invitation => { this.invitation.set(invitation); this.email = invitation.email; this.checkingInvite.set(false); },
        error: (response: HttpErrorResponse) => { this.error.set(response.error?.message || 'Could not check the invitation.'); this.checkingInvite.set(false); },
      }); return;
    }
    this.busy.set(true);
    this.auth.initialize().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: user => { this.busy.set(false); if (this.invitationToken !== null) this.retry(); else if (user) void this.router.navigateByUrl('/feedback'); },
      error: () => this.busy.set(false),
    });
  }
}
