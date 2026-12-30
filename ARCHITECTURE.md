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

Logout is POST-only, invalidates the session, clears authentication and expires both cookies. The health check stays public. New café owners have separate feedback boards; owners can create staff invitations; team listing and owner-only member removal are provided by TeamService.

## Routed frontend and feedback authors

Angular Router renders LoginPage, SignupPage and FeedbackPage inside the root RouterOutlet. The feedback route uses a functional CanActivateFn guard that waits for AuthService.initialize, which refreshes the CSRF cookie and checks the session with /api/auth/me. A missing session returns a UrlTree pointing to /login. Public auth pages use a guest guard to redirect an already signed-in user to feedback, except when an invitation fragment must be preserved for acceptance. A feedback/options 401 also triggers the session-expiry interceptor, so expiry after initial navigation returns to login.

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

memberships.user_id is a primary key and foreign key, cafe_id references cafes, and role allows OWNER or MEMBER. A partial unique index limits a café to one owner. Invitations contain cafe_id, normalized email, unique token_hash, invited_by, created_at, expires_at and used_at; InvitationService uses this table for invitation creation, preview and acceptance.

## Invitation creation and acceptance

```mermaid
sequenceDiagram
    participant O as Owner browser
    participant B as Spring Boot
    participant D as PostgreSQL
    participant S as Staff browser
    O->>B: POST /api/invitations with email, session and CSRF
    B->>D: Check current OWNER membership; store token hash and seven-day expiry
    B-->>O: Private signup link, returned once
    O-->>S: Owner shares link manually
    S->>B: POST /api/auth/invitation with token and CSRF
    B-->>S: Cafe name, invited email and expiry
    S->>B: POST /api/auth/signup with invitationToken, email and password
    B->>D: Lock invite; check email, unused status, expiry and inviting owner
    B->>D: Create user and MEMBER; mark used; commit together
    B-->>S: Account created; continue to login
```

InvitationService generates 32 random bytes with SecureRandom, encodes them as unpadded URL-safe Base64 and stores a SHA-256 digest. Since this is a high-entropy random token, the digest is a lookup key; user passwords continue to use BCrypt. No raw invitation token is stored in PostgreSQL. The token travels in a URL fragment and POST bodies, and creation/preview responses are not cached.

The invitation supplies cafe_id. The accepting browser cannot supply a membership role or select a different café. UserAccountService.createMember reuses account validation and BCrypt hashing and inserts only MEMBER. A FOR UPDATE invitation-row lock serializes acceptance attempts. Account creation, membership insertion and used_at update share one transaction; failed or expired acceptance rolls everything back. Replays are rejected before duplicate account creation. Ownership is rechecked from memberships at creation and validation.

Angular InvitationsPanel reads /api/membership and shows its controls to owners. InvitationController still enforces permission through InvitationService regardless of visibility. SignupPage reads the invite fragment, posts it for preview, shows the invited café and locks the email field; the backend independently validates that email. Invalid links display an error rather than a normal signup form. No email sender, password reset, billing or ownership-transfer system is added.

## Roles, team access and removal

TeamController obtains the requester ID from AccountPrincipal, and TeamService reads the current membership. GET /api/team lists only members with the resolved cafe_id and returns a deliberately limited DTO containing user ID, email, role and join time. No account password hashes are selected.

DELETE /api/team/{userId} requires an OWNER membership. TeamService locks the café row and rechecks the requester, rejects owner self-removal, and deletes only a matching MEMBER membership in the same café. Keeping the account preserves historical feedback.created_by links. No ownership-transfer, extra owner, account deletion or role-editing API is added.

```mermaid
sequenceDiagram
    participant O as Owner browser
    participant B as Spring Boot
    participant D as PostgreSQL
    participant M as Member browser
    O->>B: DELETE /api/team/memberId with session and CSRF
    B->>D: Check current OWNER; lock cafe; reject self-removal
    B->>D: Delete MEMBER membership in that cafe; commit
    B-->>O: 204 No Content
    M->>B: Next request with existing login session
    B->>D: Look up current membership
    D-->>B: No membership
    B-->>M: 403 Forbidden
```

FeedbackService.categorise uses the same server-side membership lookup and an UPDATE constrained by both entry ID and cafe_id. Both roles can categorise; foreign IDs return 404. The update does not change created_by, created_at or the monthly count. Category values are parsed as FeedbackCategory, including null to clear an optional category.

Angular's /team route uses the existing auth guard. TeamPage renders the member list and owner controls; InvitationsPanel continues to enforce its own visible role check. These UI checks do not authorize requests. FeedbackAuthenticationFilter also covers team requests so anonymous writes return 401 before CSRF validation; signed-in writes still require a valid CSRF cookie/header.

## Returning staff

A removed account can still log in, but MembershipService blocks café access until a new invitation is accepted. Invitation preview reports whether the invited email has an existing account. Angular preserves the invite fragment through login and offers explicit acceptance instead of duplicate signup.

POST /api/invitations/accept requires the session and CSRF. InvitationService.acceptExisting locks the invitation and the user row, checks that the session account matches the invited email and has no current membership, then inserts a MEMBER membership and consumes the invitation in one transaction. Locking the user row serializes different invitations for the same account. Expired/used links and conflicting memberships leave the invitation and account unchanged. There is no change to password hashes, feedback authors or the existing migrations.

## Weekly database counts

WeeklyReportController accepts a date and takes the account ID from the session. WeeklyReportService reads the current membership and converts the containing Sunday and next Sunday from Asia/Amman local midnight into database instants. A read-only repeatable-read transaction groups only that café's feedback with SQL COUNT(*) by category and source, including the start and excluding the end. The service adds zero-valued fixed choices and sums the database groups into the total. No AI service is called.

Angular's guarded /reports/weekly page selects a date, displays the returned Sunday-to-Saturday range, and renders the category and source counts. Changing weeks cancels the preceding request. Failed requests clear old counts and offer retry; 401 responses use the existing session-expiry redirect. Both roles are allowed, and removed members fail the fresh membership lookup.

## AI themes

V5 adds weekly_summaries (unique café/week, overall text, generator account, timestamp, input fingerprint and revision), summary_themes (up to five positioned themes), and theme_comments (links to original feedback). The saved-result endpoint checks current membership; generation and edits also require OWNER. GET counts remain independent of all AI code.

WeeklySummaryService reads an owner-authorized input snapshot using WeeklyWindow. ThemeGenerator partitions full comment text into bounded inputs and merges structured drafts; GroqClient sends only string IDs and text to the fixed Groq model with a strict schema, hidden reasoning, completion limits and timeouts. It validates each response and accepts only citations supplied in that individual request. No account email, password or session cookie is sent to the model.

```mermaid
flowchart TD
    A["Owner: Generate summary"] --> B["API: session, CSRF and current owner"]
    B --> C["PostgreSQL: this cafe and week"]
    B --> D["Groq: bounded comments and draft merging"]
    D --> E["API: validate citations and recheck input"]
    E --> C
```

Network calls run outside database transactions. Saving locks the café row, checks current ownership, compares the full input fingerprint and prior summary revision, and verifies citations in the café/week input again. Themes and their support links are replaced atomically only after all checks pass. Rename/remove operations update the revision so an in-flight generation cannot overwrite an owner correction. Failed generation leaves the previous summary untouched. Both roles read the original supporting text through café/week-scoped joins. The Angular panel loads saved summaries separately from database counts and ignores stale responses after a week change.
