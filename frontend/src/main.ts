import { Component, inject, signal } from '@angular/core';
import { bootstrapApplication } from '@angular/platform-browser';
import { FormsModule } from '@angular/forms';
import { HttpClient, HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { forkJoin } from 'rxjs';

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
}

interface Board {
  cafeName: string;
  entries: Feedback[];
  usedThisMonth: number;
  monthlyLimit: number;
  resetsAt: string;
  timeZone: string;
}

@Component({
  selector: 'app-root',
  imports: [FormsModule],
  templateUrl: './app.html',
  styleUrl: './app.css',
})
class AppComponent {
  private readonly http = inject(HttpClient);
  readonly board = signal<Board | null>(null);
  readonly options = signal<Options>({ sources: [], categories: [] });
  readonly loading = signal(true);
  readonly saving = signal(false);
  readonly error = signal('');
  readonly success = signal('');
  comment = '';
  source = '';
  category = '';
  private attemptedPayload = '';
  private requestId = '';

  constructor() {
    this.refresh();
  }

  refresh(): void {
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
      error: () => {
        this.error.set('Could not load feedback. Check that the backend and database are running, then refresh.');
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
        this.error.set(response.error?.message ||
          'Could not confirm the save. Refresh the list before retrying.');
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

bootstrapApplication(AppComponent, { providers: [provideHttpClient()] }).catch(console.error);
