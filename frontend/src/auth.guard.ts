import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { catchError, map, of } from 'rxjs';
import { AuthService } from './auth';

// Check the server session before rendering protected content, including on reload.
export const authGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  const router = inject(Router);
  return auth.initialize().pipe(
    map(user => user ? true : router.createUrlTree(['/login'])),
    catchError(() => of(router.createUrlTree(['/login']))),
  );
};

export const guestGuard: CanActivateFn = (route) => {
  const auth = inject(AuthService);
  const router = inject(Router);
  return auth.initialize().pipe(
    map(user => {
      if (!user) return true;
      const fragment = route.fragment;
      if (new URLSearchParams(fragment || '').has('invite')) {
        // Returning staff must be able to accept a link while already logged in.
        return route.routeConfig?.path === 'signup' ? true
          : router.createUrlTree(['/signup'], {fragment: fragment ?? undefined});
      }
      return router.createUrlTree(['/feedback']);
    }),
    // A connection failure leaves the login/signup page available with a retry button.
    catchError(() => of(true)),
  );
};
