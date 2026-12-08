import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from './auth';

@Component({ selector: 'app-login-page', imports: [FormsModule, RouterLink], templateUrl: './login.page.html' })
export class LoginPage {
  readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  readonly busy = signal(false);
  readonly error = signal('');
  email = this.auth.suggestedEmail();
  password = '';

  submit(): void {
    if (this.busy() || !this.auth.ready()) return;
    this.error.set('');
    this.auth.notice.set('');
    if (!this.email.trim() || !this.password) { this.error.set('Enter your email and password.'); return; }
    this.busy.set(true);
    this.auth.login(this.email, this.password).subscribe({
      next: () => {
        this.password = '';
        this.auth.suggestedEmail.set(this.email.trim());
        void this.router.navigateByUrl('/feedback', { replaceUrl: true }).finally(() => this.busy.set(false));
      },
      error: (response: HttpErrorResponse) => {
        this.password = '';
        this.busy.set(false);
        this.error.set(response.error?.message || 'Could not log in. Please try again.');
      },
    });
  }

  retry(): void {
    this.busy.set(true);
    this.auth.initialize().subscribe({
      next: user => { this.busy.set(false); if (user) void this.router.navigateByUrl('/feedback'); },
      error: () => this.busy.set(false),
    });
  }
}
