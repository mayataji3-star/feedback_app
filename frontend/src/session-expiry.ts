import { inject } from '@angular/core';
import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';
import { AuthService } from './auth';

// The route guard covers navigation; this covers a session expiring while a page is open.
export const sessionExpiryInterceptor: HttpInterceptorFn = (request, next) => {
  const auth = inject(AuthService);
  const router = inject(Router);
  return next(request).pipe(catchError((error: HttpErrorResponse) => {
    if (error.status === 401 && /^\/api\/(reports(?:[/?]|$)|feedback(?:[/?]|$)|options(?:[/?]|$)|invitations(?:[/?]|$)|membership(?:[/?]|$)|team(?:[/?]|$))/.test(request.url)) {
      auth.user.set(null);
      auth.ready.set(false);
      auth.notice.set('Your session ended. Please log in again.');
      void router.navigateByUrl('/login', { replaceUrl: true });
    }
    return throwError(() => error);
  }));
};
