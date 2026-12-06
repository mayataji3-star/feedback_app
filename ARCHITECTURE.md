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

POST requests require Spring Security's session-backed CSRF token. Angular reads the masked token from /api/auth/csrf and attaches it in X-CSRF-TOKEN. Tokens are refreshed after authentication and logout. The JSESSIONID cookie is HttpOnly and SameSite=Lax; Secure is configurable for HTTPS. Logout is POST-only, invalidates the session, clears authentication and expires the cookie. Feedback APIs require authentication and take the author ID from the principal, never from client JSON. The current sample café is shared; organisation access control is a later step.
