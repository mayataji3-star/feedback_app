import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';
import { AuthService } from './auth';

interface Choice {
  value: string;
  label: string;
}

interface Options {
  sources: Choice[];
  categories: Choice[];
}

interface Feedback {
  id: number;
  comment: string;
  source: string;
  category: string | null;
  createdAt: string;
  authorEmail: string | null;
}

interface Board {
  cafeName: string;
  role: string;
  entries: Feedback[];
  usedThisMonth: number;
  monthlyLimit: number;
  resetsAt: string;
  timeZone: string;
}

@Component({
  selector: 'app-feedback-page',
  imports: [FormsModule, RouterLink],
  templateUrl: './feedback.page.html',
})
export class FeedbackPage {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  readonly auth = inject(AuthService);
  readonly board = signal<Board | null>(null);
  readonly options = signal<Options>({ sources: [], categories: [] });
  readonly loading = signal(true);
  readonly saving = signal(false);
  readonly signingOut = signal(false);
  readonly changingCategory = signal<number | null>(null);
  readonly error = signal('');
  readonly success = signal('');
  comment = '';
  source = '';
  category = '';
  private attemptedPayload = '';
  private requestId = '';

  constructor() { this.refresh(); }

  logout(): void {
    if (this.signingOut() || this.saving() || this.changingCategory() !== null) return;
    this.signingOut.set(true);
    this.error.set('');
    this.auth.logout().subscribe({
      next: () => {
        this.auth.notice.set('You are logged out.');
        void this.router.navigateByUrl('/login', { replaceUrl: true });
      },
      error: () => {
        this.signingOut.set(false);
        if (!this.auth.user()) {
          void this.router.navigateByUrl('/login', { replaceUrl: true });
        } else {
          this.error.set('Could not log out. Please try again.');
        }
      },
    });
  }

  refresh(): void {
    if (!this.auth.user()) return;
    this.loading.set(true);
    this.error.set('');
    forkJoin({
      board: this.http.get<Board>('/api/feedback'),
      options: this.http.get<Options>('/api/options'),
    }).subscribe({
      next: (response) => {
        this.board.set(response.board);
        this.options.set(response.options);
        this.loading.set(false);
      },
      error: (response: HttpErrorResponse) => {
        if (response.status === 401) return;
        this.board.set(null);
        this.error.set(response.error?.message || 'Could not load feedback. Check that the backend and database are running, then refresh.');
        this.loading.set(false);
      },
    });
  }

  save(): void {
    const board = this.board();
    if (this.saving() || this.loading() || !board) {
      return;
    }
    this.error.set('');
    this.success.set('');
    if (!this.comment.trim() || !this.source || this.comment.length > 2000) {
      this.error.set('Write a comment of up to 2,000 characters and choose its source.');
      return;
    }
    const fields = {
      comment: this.comment.trim(),
      source: this.source,
      category: this.category || null,
    };
    // Keep the same request ID when retrying an unchanged comment after a network failure.
    const payload = JSON.stringify(fields);
    if (payload !== this.attemptedPayload) {
      this.attemptedPayload = payload;
      this.requestId = crypto.randomUUID();
    }
    this.saving.set(true);
    this.http.post<Feedback>('/api/feedback', { ...fields, requestId: this.requestId }).subscribe({
      next: () => {
        this.comment = '';
        this.source = '';
        this.category = '';
        this.attemptedPayload = '';
        this.requestId = '';
        this.saving.set(false);
        this.success.set('Feedback saved.');
        this.refresh();
      },
      error: (response: HttpErrorResponse) => {
        this.saving.set(false);
        if (response.status === 401) return;
        this.error.set(response.error?.message ||
          'Could not confirm the save. Refresh the list before retrying.');
      },
    });
  }

  updateCategory(entry: Feedback, category: string): void {
    if (this.changingCategory() !== null) return;
    this.changingCategory.set(entry.id); this.error.set(''); this.success.set('');
    this.http.patch<Feedback>(`/api/feedback/${entry.id}/category`, {category: category || null}).subscribe({
      next: updated => {
        this.board.update(board => board ? {...board, entries: board.entries.map(row => row.id === updated.id ? updated : row)} : null);
        this.changingCategory.set(null); this.success.set('Category updated.');
      },
      error: (response: HttpErrorResponse) => {
        this.changingCategory.set(null);
        if (response.status === 403) this.board.set(null);
        this.error.set(response.error?.message || 'Could not update the category. Refresh and try again.');
      },
    });
  }

  label(choices: Choice[], value: string | null): string {
    return choices.find(choice => choice.value === value)?.label || 'Uncategorized';
  }

  date(value: string): string {
    return new Intl.DateTimeFormat('en-GB', {
      dateStyle: 'medium',
      timeStyle: 'short',
      timeZone: 'Asia/Amman',
    }).format(new Date(value));
  }

  resetDate(value: string): string {
    return new Intl.DateTimeFormat('en-GB', {
      dateStyle: 'long',
      timeZone: 'Asia/Amman',
    }).format(new Date(value));
  }
}
