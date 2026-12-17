import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from './auth';

@Component({ selector: 'app-signup-page', imports: [FormsModule, RouterLink], templateUrl: './signup.page.html' })
export class SignupPage {
  readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  readonly busy = signal(false);
  readonly error = signal('');
  cafeName = '';
  email = '';
  password = '';

  submit(): void {
    if (this.busy() || !this.auth.ready()) return;
    this.error.set('');
    if (!this.cafeName.trim() || this.cafeName.trim().length > 120 || !this.email.trim() || Array.from(this.password).length < 12) {
      this.error.set('Enter a cafe name (up to 120 characters), an email and a password with at least 12 characters.');
      return;
    }
    this.busy.set(true);
    this.auth.signup(this.email, this.password, this.cafeName).subscribe({
      next: user => {
        this.password = '';
        this.auth.suggestedEmail.set(user.email);
        this.auth.notice.set('Your cafe and owner account were created. Log in with your email and password.');
        void this.router.navigateByUrl('/login', { replaceUrl: true }).finally(() => this.busy.set(false));
      },
      error: (response: HttpErrorResponse) => {
        this.password = '';
        this.busy.set(false);
        this.error.set(response.error?.message || 'Could not create the account. Please try again.');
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
