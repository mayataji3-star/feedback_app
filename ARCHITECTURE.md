# Feedback request flow

```mermaid
flowchart TD
    A["Angular page"] --> B["Proxy or nginx"]
    B --> C["Spring Boot API and service"]
    C --> D["PostgreSQL"]
    D --> C
    C --> B
    B --> A
```

Angular sends a request through its development proxy or nginx to the Spring Boot controller. The controller validates the input and calls the service. The service reads or writes PostgreSQL and sends the saved entry back through the controller to Angular.

Angular fetches the source and category choices from the backend. On save, it submits the comment, choice values and a request UUID. The Java request record rejects missing and invalid values before the service runs.

The service selects the sample café server-side, locks its row and checks for an earlier save with the same request ID. It counts entries in the current Jordan calendar month and rejects a new save once the count reaches 50. A successful transaction inserts the entry and returns its fields. The UI refreshes its list and monthly count. The café lock makes concurrent submissions wait their turn, and the unique request ID avoids duplicate entries on an unchanged retry.

Flyway creates the tables using versioned SQL. Feedback has a primary key, a café foreign key, fixed-choice constraints, a nonblank comment constraint, and a unique café/request pair. A café/date index supports the monthly count and newest-first list. Backend credentials come from environment variables or the local development defaults.

The health link uses /api/health, forwarded to Spring Boot's /actuator/health. Angular's development proxy forwards this request in the learning workflow. In Docker, nginx does that forwarding.

## Session authentication

V3 creates users with a case-insensitive unique email index and adds nullable feedback.created_by. UserAccountService hashes signup passwords with the PasswordEncoder bean. AccountPrincipal extends Spring Security's User so password credentials are erased after successful authentication.

The Angular form submits signup as JSON and login as form-encoded email/password. Spring Security's form-login filter loads the account with UserDetailsService, verifies BCrypt, rotates the session ID, and persists the authenticated principal in the server-side HTTP session. Login failures always return the same 401 message. The frontend reads /api/auth/me on page load and shows the logged-in email.

Spring Security's CookieCsrfTokenRepository writes a readable XSRF-TOKEN cookie and expects the same value in X-XSRF-TOKEN. GET /api/auth/csrf forces token creation and returns 204. Angular's provideHttpClient(withXsrfConfiguration(...)) supplies the built-in interceptor: it reads the cookie and adds the header on state-changing relative requests. No custom CSRF interceptor or token storage is needed. Login and logout clear the old token; the next CSRF bootstrap request supplies a fresh cookie.

SpaCsrfTokenRequestHandler follows Spring Security's SPA integration: it materializes deferred tokens into cookies, accepts raw header values from Angular, and retains XOR masking for form attributes. The session cookie JSESSIONID remains HttpOnly. Both cookies use SameSite=Lax, and Secure is configurable for HTTPS. The readable CSRF cookie is not an authentication credential.

FeedbackAuthenticationFilter runs after the session security context is loaded and before CsrfFilter. It returns 401 for anonymous feedback requests, including POSTs that have no CSRF token. Authenticated requests continue through normal CSRF and authorization checks; missing or mismatched CSRF data returns 403. The controller gets the account ID from the authenticated principal and passes it to the feedback service as created_by. Client-supplied author fields are rejected, and query parameters cannot override the session author.

Logout is POST-only, invalidates the session, clears authentication and expires both cookies. The health check stays public. The current sample café is shared; organisation access control is a later step.

## Routed frontend and feedback authors

Angular Router renders LoginPage, SignupPage and FeedbackPage inside the root RouterOutlet. The feedback route uses a functional CanActivateFn guard that waits for AuthService.initialize, which refreshes the CSRF cookie and checks the session with /api/auth/me. A missing session returns a UrlTree pointing to /login. Public auth pages use a guest guard to redirect an already signed-in user to feedback. A feedback/options 401 also triggers the session-expiry interceptor, so expiry after initial navigation returns to login.

The API joins feedback.created_by to users.id with a LEFT JOIN and selects only the author's email as authorEmail. The join preserves old comments with no author and does not return password hashes. New feedback, list responses, individual lookup and idempotent retries all include the authorEmail field. Angular renders the email with text interpolation and shows Unknown (older feedback) when it is null. This uses the existing V3 schema; no additional migration or account-name field is introduced.
