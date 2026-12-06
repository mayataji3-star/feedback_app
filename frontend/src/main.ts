import { Component, inject, signal } from '@angular/core';
import { bootstrapApplication } from '@angular/platform-browser';
import { FormsModule } from '@angular/forms';
import { HttpClient, HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { forkJoin } from 'rxjs';
import { AuthService, csrfInterceptor } from './auth';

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
  readonly auth = inject(AuthService);
  readonly authLoading = signal(true);
  readonly authReady = signal(false);
  readonly authBusy = signal(false);
  readonly authError = signal('');
  readonly authNotice = signal('');
  authMode: 'login' | 'signup' = 'login';
  authEmail = '';
  authPassword = '';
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

  constructor() { this.checkSession(); }

  checkSession(): void {
    this.authLoading.set(true);
    this.authReady.set(false);
    this.authError.set('');
    this.auth.initialize().subscribe({
      next: user => {
        this.authLoading.set(false);
        this.authReady.set(true);
        this.loading.set(false);
        if (user) this.refresh();
      },
      error: () => {
        this.authLoading.set(false);
        this.loading.set(false);
        this.authError.set('Could not connect. Check that the backend and database are running, then try again.');
      },
    });
  }

  setAuthMode(mode: 'login' | 'signup'): void {
    this.authMode = mode;
    this.authPassword = '';
    this.authError.set('');
    this.authNotice.set('');
  }

  submitAuth(): void {
    if (this.authBusy() || !this.authReady()) return;
    this.authError.set('');
    this.authNotice.set('');
    if (!this.authEmail.trim() || !this.authPassword) {
      this.authError.set('Enter your email and password.');
      return;
    }
    if (this.authMode === 'signup' && Array.from(this.authPassword).length < 12) {
      this.authError.set('Use a password with at least 12 characters.');
      return;
    }
    this.authBusy.set(true);
    const signingUp = this.authMode === 'signup';
    const request = signingUp ? this.auth.signup(this.authEmail, this.authPassword) : this.auth.login(this.authEmail, this.authPassword);
    request.subscribe({
      next: () => {
        this.authPassword = '';
        this.authBusy.set(false);
        if (signingUp) {
          this.authMode = 'login';
          this.authNotice.set('Account created. Log in with your email and password.');
        } else {
          this.authNotice.set('');
          this.refresh();
        }
      },
      error: (response: HttpErrorResponse) => {
        this.authPassword = '';
        this.authBusy.set(false);
        this.authError.set(response.error?.message || 'Could not complete the request. Please try again.');
      },
    });
  }

  logout(): void {
    if (this.authBusy() || this.saving()) return;
    this.authBusy.set(true);
    this.authError.set('');
    this.auth.logout().subscribe({
      next: () => {
        this.clearBoard();
        this.authBusy.set(false);
        this.authNotice.set('You are logged out.');
      },
      error: () => {
        this.authBusy.set(false);
        if (!this.auth.user()) this.clearBoard();
        this.authError.set('Could not finish the request. Refresh the page to check your session.');
      },
    });
  }

  private clearBoard(): void {
    this.board.set(null);
    this.comment = ''; this.source = ''; this.category = '';
    this.attemptedPayload = ''; this.requestId = '';
    this.error.set(''); this.success.set('');
  }

  private sessionExpired(): void {
    this.auth.user.set(null);
    this.clearBoard();
    this.authNotice.set('Your session ended. Please log in again.');
    this.checkSession();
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
        if (response.status === 401) { this.sessionExpired(); return; }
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
        if (response.status === 401) { this.sessionExpired(); return; }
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

bootstrapApplication(AppComponent, { providers: [provideHttpClient(withInterceptors([csrfInterceptor]))] }).catch(console.error);
