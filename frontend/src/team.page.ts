import { Component, inject, signal, DestroyRef } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from './auth';
import { InvitationsPanel } from './invitations.panel';

interface Member { userId: number; email: string; role: string; joinedAt: string; }
interface Team { cafeName: string; role: string; currentUserId: number; members: Member[]; }
@Component({selector: 'app-team-page', imports: [RouterLink, InvitationsPanel], templateUrl: './team.page.html'})
export class TeamPage {
  private readonly http = inject(HttpClient);
  private readonly destroyRef = inject(DestroyRef);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  readonly team = signal<Team | null>(null);
  readonly busy = signal(false);
  readonly removing = signal<number | null>(null);
  readonly error = signal('');
  readonly notice = signal('');
  constructor() { this.refresh(); }
  refresh(): void {
    this.busy.set(true); this.error.set('');
    this.http.get<Team>('/api/team').pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: team => { this.team.set(team); this.busy.set(false); },
      error: (response: HttpErrorResponse) => {
        this.team.set(null); this.busy.set(false);
        this.error.set(response.error?.message || 'Could not load the team. Try again.');
      },
    });
  }
  remove(member: Member): void {
    const team = this.team();
    if (this.removing() !== null || !team || team.role !== 'OWNER' || member.role !== 'MEMBER') return;
    if (!window.confirm(`Remove ${member.email} from this cafe? They will lose access immediately.`)) return;
    this.removing.set(member.userId); this.error.set(''); this.notice.set('');
    this.http.delete<void>(`/api/team/${member.userId}`).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        this.removing.set(null); this.notice.set(`${member.email} was removed from the cafe.`); this.refresh();
      },
      error: (response: HttpErrorResponse) => {
        this.removing.set(null); this.error.set(response.error?.message || 'Could not remove the member. Refresh and try again.');
      },
    });
  }
  logout(): void {
    if (this.busy() || this.removing() !== null) return;
    this.busy.set(true);
    this.auth.logout().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => { this.auth.notice.set('You are logged out.'); void this.router.navigateByUrl('/login', {replaceUrl: true}); },
      error: () => { this.busy.set(false); this.error.set('Could not log out. Try again.'); },
    });
  }
}
