import { Component, inject, signal, DestroyRef } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';

interface CreatedInvite { invitePath: string; cafeName: string; email: string; expiresAt: string; }
@Component({selector: 'app-invitations-panel', imports: [FormsModule], templateUrl: './invitations.panel.html'})
export class InvitationsPanel {
  private readonly http = inject(HttpClient);
  private readonly destroyRef = inject(DestroyRef);
  readonly owner = signal(false);
  readonly busy = signal(false);
  readonly error = signal('');
  readonly invite = signal<CreatedInvite | null>(null);
  readonly link = signal('');
  readonly copyNotice = signal('');
  email = '';
  constructor() {
    this.http.get<{role: string}>('/api/membership').pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: membership => this.owner.set(membership.role === 'OWNER'),
      error: () => this.error.set('Could not load invitation permissions. Refresh the page to try again.'),
    });
  }
  create(): void {
    if (this.busy() || !this.owner() || !this.email.trim()) return;
    this.busy.set(true); this.error.set(''); this.copyNotice.set(''); this.invite.set(null); this.link.set('');
    this.http.post<CreatedInvite>('/api/invitations', {email: this.email.trim()})
      .pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
        next: invite => {
          this.invite.set(invite);
          this.link.set(new URL(invite.invitePath, window.location.origin).href);
          this.busy.set(false);
        },
        error: (response: HttpErrorResponse) => {
          this.busy.set(false);
          if (response.status === 403) this.owner.set(false);
          this.error.set(response.error?.message || 'Could not create the invitation. Try again.');
        },
      });
  }
  async copy(): Promise<void> {
    try { await navigator.clipboard.writeText(this.link()); this.copyNotice.set('Link copied. Send it to the invited person.'); }
    catch { this.copyNotice.set('Select the link below and copy it manually.'); }
  }
  expiry(value: string): string {
    return new Intl.DateTimeFormat('en-GB', {dateStyle: 'medium', timeStyle: 'short', timeZone: 'Asia/Amman'}).format(new Date(value));
  }
}
