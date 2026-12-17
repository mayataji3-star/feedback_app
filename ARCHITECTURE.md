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

The service resolves the current user's café from memberships on every request, locks its row and checks for an earlier save with the same request ID. It counts entries in the current Jordan calendar month and rejects a new save once the count reaches 50. A successful transaction inserts the entry and returns its fields. The UI refreshes its list and monthly count. The café lock makes concurrent submissions wait their turn, and the unique request ID avoids duplicate entries on an unchanged retry.

Flyway creates the tables using versioned SQL. Feedback has a primary key, a café foreign key, fixed-choice constraints, a nonblank comment constraint, and a unique café/request pair. A café/date index supports the monthly count and newest-first list. Backend credentials come from environment variables or the local development defaults.

The health link uses /api/health, forwarded to Spring Boot's /actuator/health. Angular's development proxy forwards this request in the learning workflow. In Docker, nginx does that forwarding.

## Session authentication

V3 creates users with a case-insensitive unique email index and adds nullable feedback.created_by. UserAccountService hashes signup passwords with the PasswordEncoder bean. AccountPrincipal extends Spring Security's User so password credentials are erased after successful authentication.

The Angular form submits signup as JSON and login as form-encoded email/password. Spring Security's form-login filter loads the account with UserDetailsService, verifies BCrypt, rotates the session ID, and persists the authenticated principal in the server-side HTTP session. Login failures always return the same 401 message. The frontend reads /api/auth/me on page load and shows the logged-in email.

Spring Security's CookieCsrfTokenRepository writes a readable XSRF-TOKEN cookie and expects the same value in X-XSRF-TOKEN. GET /api/auth/csrf forces token creation and returns 204. Angular's provideHttpClient(withXsrfConfiguration(...)) supplies the built-in interceptor: it reads the cookie and adds the header on state-changing relative requests. No custom CSRF interceptor or token storage is needed. Login and logout clear the old token; the next CSRF bootstrap request supplies a fresh cookie.

SpaCsrfTokenRequestHandler follows Spring Security's SPA integration: it materializes deferred tokens into cookies, accepts raw header values from Angular, and retains XOR masking for form attributes. The session cookie JSESSIONID remains HttpOnly. Both cookies use SameSite=Lax, and Secure is configurable for HTTPS. The readable CSRF cookie is not an authentication credential.

FeedbackAuthenticationFilter runs after the session security context is loaded and before CsrfFilter. It returns 401 for anonymous feedback requests, including POSTs that have no CSRF token. Authenticated requests continue through normal CSRF and authorization checks; missing or mismatched CSRF data returns 403. The controller gets the account ID from the authenticated principal and passes it to the feedback service as created_by. Client-supplied author fields are rejected, and query parameters cannot override the session author.

Logout is POST-only, invalidates the session, clears authentication and expires both cookies. The health check stays public. New café owners have separate feedback boards; invitation and team-management actions will be added separately.

## Routed frontend and feedback authors

Angular Router renders LoginPage, SignupPage and FeedbackPage inside the root RouterOutlet. The feedback route uses a functional CanActivateFn guard that waits for AuthService.initialize, which refreshes the CSRF cookie and checks the session with /api/auth/me. A missing session returns a UrlTree pointing to /login. Public auth pages use a guest guard to redirect an already signed-in user to feedback. A feedback/options 401 also triggers the session-expiry interceptor, so expiry after initial navigation returns to login.

The API joins feedback.created_by to users.id with a LEFT JOIN and selects only the author's email as authorEmail. The join preserves old comments with no author and does not return password hashes. New feedback, list responses, individual lookup and idempotent retries all include the authorEmail field. Angular renders the email with text interpolation and shows Unknown (older feedback) when it is null. This uses the existing V3 schema; no additional migration or account-name field is introduced.

## Login and saving feedback

```mermaid
sequenceDiagram
    participant A as Angular browser
    participant S as Spring Security and API
    participant D as PostgreSQL
    A->>S: GET /api/auth/csrf
    S-->>A: XSRF-TOKEN cookie
    A->>S: POST /api/auth/login with email, password and CSRF header
    S->>D: Load account and BCrypt password hash
    D-->>S: Account and hash
    Note over S: Verify password and create authenticated session
    S-->>A: Account details and HttpOnly JSESSIONID cookie
    A->>S: GET /api/auth/csrf to refresh CSRF cookie
    S-->>A: Fresh XSRF-TOKEN cookie
    A->>S: POST /api/feedback with session cookie and CSRF header
    Note over S: Check session, CSRF and input; take author ID from session
    S->>D: Insert feedback with created_by
    D-->>S: Saved feedback and author email
    S-->>A: 201 Created with saved entry
```

Angular sends the session cookie automatically. Its HttpClient reads the CSRF cookie and sends the token in the X-XSRF-TOKEN header for state-changing relative requests. The backend returns 401 for anonymous feedback requests and 403 for authenticated writes with an invalid CSRF token. The browser cannot choose the feedback author.


## Café signup and membership lookup

```mermaid
sequenceDiagram
    participant A as Angular
    participant B as Spring Boot
    participant D as PostgreSQL
    A->>B: Signup with email, password, cafeName and CSRF
    B->>D: Begin transaction; insert user with BCrypt hash
    B->>D: Insert named cafe and OWNER membership
    B->>D: Commit all three, or roll back on failure
    B-->>A: 201 with account details
    A->>B: Feedback request with login session cookie
    B->>D: Find current membership using session user ID
    B->>D: Query feedback WHERE cafe_id matches membership
    B-->>A: This cafe's feedback, or 404 for another cafe's ID
```

V4 removes cafes.is_demo and adds memberships and invitations. MembershipService.require reads memberships using the authenticated user's ID. FeedbackController supplies that ID from AccountPrincipal; FeedbackService uses the resulting café ID for list, lookup, retry, save and monthly-count queries. Café locking continues to serialize saves for the monthly cap. The browser cannot choose the café or author. A missing membership returns 403 on feedback/options; it is not cached at login.

```mermaid
erDiagram
    USERS ||--o| MEMBERSHIPS : belongs_through
    CAFES ||--o{ MEMBERSHIPS : has
    CAFES ||--o{ FEEDBACK : contains
    USERS o|--o{ FEEDBACK : authors
    CAFES ||--o{ INVITATIONS : has
    USERS ||--o{ INVITATIONS : invites
```

memberships.user_id is a primary key and foreign key, cafe_id references cafes, and role allows OWNER or MEMBER. A partial unique index limits a café to one owner. Invitations contain cafe_id, normalized email, unique token_hash, invited_by, created_at, expires_at and used_at; the table is prepared for the later invitation service.
