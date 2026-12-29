# Café Feedback Board

A web app for café staff to save customer feedback and view it in one place.

[![Project checks](https://github.com/mayataji3-star/feedback_app/actions/workflows/ci.yml/badge.svg)](https://github.com/mayataji3-star/feedback_app/actions/workflows/ci.yml)

## Requirements

To run everything in Docker:
- Docker Desktop with the engine running
- Git

For development outside Docker:
- Java JDK 21
- Maven
- Node.js and npm

Local development has used Node 26.13.1. GitHub Actions and the frontend Docker build use Node 24.22.1.

## Run with Docker

Clone the repository:

```bash
git clone https://github.com/mayataji3-star/feedback_app.git
cd feedback_app
```

Start the application:

```bash
docker compose up --build -d
```

Open http://localhost:4200.

The first build downloads dependencies and may take several minutes.

## Run the development servers separately

Start PostgreSQL from the repository root:

```bash
docker compose up -d --wait database
```

In a second terminal:

```bash
cd backend
mvn spring-boot:run
```

In a third terminal:

```bash
cd frontend
npm ci
npm start
```

On Windows, START_HERE.cmd starts the database and opens both development terminals.

## Database configuration

The backend uses these environment variables:

| Variable | Default for local development |
| --- | --- |
| SPRING_DATASOURCE_URL | jdbc:postgresql://localhost:5432/cafe_feedback |
| SPRING_DATASOURCE_USERNAME | cafe_app |
| SPRING_DATASOURCE_PASSWORD | cafe_local_dev |

Docker Compose sets the backend database address to database:5432.

For Docker, override the password by setting SPRING_DATASOURCE_PASSWORD in an ignored .env file. When running Java directly, set the same variable in the backend terminal; Maven does not automatically load .env files.

PostgreSQL initializes its password when the database volume is first created. Changing an environment variable does not change an existing database password.

Flyway applies the versioned SQL migrations in backend/src/main/resources/db/migration.

## Features

- Add and list feedback within the signed-in user's café.
- Reject blank comments and comments over 2,000 characters.
- Require a source from a fixed backend-defined list.
- Allow an optional category from a fixed list.
- Display saved feedback newest first.
- Keep saved feedback after refreshing or restarting.
- Allow 50 new entries per café per calendar month in Asia/Amman.
- Reject entry 51 with HTTP 409 while keeping existing entries readable.
- Prevent unchanged retries from creating duplicate entries.

## Pages and navigation

| Path | Page | Access |
| --- | --- | --- |
| /login | Log in | Signed-out users |
| /signup | Create an account | Signed-out users |
| /feedback | Feedback form and saved list | Signed-in users |
| /reports/weekly | Weekly database counts | Signed-in café members |
| /team | Café team, invitations and member removal | Signed-in café members |

The root address redirects to /feedback. Its Angular authGuard verifies the session with /api/auth/me before the feedback component is displayed and returns a login redirect when no user is signed in. Signed-in users visiting /login or /signup normally return to /feedback. Invitation fragments are preserved through login, and /signup#invite=TOKEN remains available to signed-in users for explicit acceptance. If the backend cannot be reached, the login/signup page provides a retry action.

The feedback page shows the signed-in email and a logout button. Each entry's Added by label comes from the author's email returned by the API. Accounts currently have no separate display-name field. Legacy feedback without created_by is labelled Unknown (older feedback). If a feedback request receives 401 while the page is open, the session-expiry interceptor clears the client user state and redirects to login.

The route guard controls page navigation; the backend independently enforces session authentication and CSRF protection.

## Café creation and existing data

Sign-up requires a café name. Each new account gets its own café and exactly one OWNER membership. Duplicate café names are allowed: the database ID identifies the café. The backend takes the café from the current membership on each feedback/options request. Feedback IDs outside that café return 404; monthly usage is counted separately for each café.

Flyway V4 is active in backend/src/main/resources/db/migration. It keeps the old shared café's ID and feedback and renames it Existing Cafe. The oldest existing account becomes its owner and the remaining existing accounts become members. Existing password hashes and feedback author links remain unchanged. If there are no existing users, historical anonymous feedback is retained without assigning an invented owner.

Memberships enforce one café per user and at most one owner per café. Signup creates the owner membership in the same transaction as the account. A missing or removed membership blocks feedback and options with 403 even if the login session remains valid. Anonymous requests still return 401.

## Accounts and sessions

Choose **Sign up**, enter a café name (1–120 characters), an email and a password of at least 12 characters, then log in. Signup creates the user, café and OWNER membership in one transaction. A failure rolls back all three. Email matching ignores letter case. Passwords are stored as BCrypt hashes; passwords longer than 72 UTF-8 bytes are rejected.

Spring Security authenticates requests with an HttpOnly JSESSIONID session cookie. The browser sends it automatically to the same address as the frontend. Sessions expire after 30 minutes of inactivity. Log out invalidates the session and deletes its cookie. Current-user responses contain only the account ID, email and creation date.

Angular calls GET /api/auth/csrf to obtain the XSRF-TOKEN cookie. This endpoint returns 204; the token is delivered in Set-Cookie rather than JSON. Angular's built-in HttpClient XSRF interceptor automatically reads that cookie and adds X-XSRF-TOKEN to state-changing relative API requests. Spring Security checks that the cookie and header match. The frontend obtains a fresh cookie after login and logout.

| Cookie | Purpose | JavaScript can read it? |
| --- | --- | --- |
| JSESSIONID | Identifies the server-side login session | No: HttpOnly |
| XSRF-TOKEN | Supplies the value HttpClient puts in X-XSRF-TOKEN | Yes, so Angular can read it |

A CSRF cookie does not log anyone in. Feedback listing, individual feedback lookup and saving require an authenticated session. Anonymous feedback requests return 401, including POSTs without a token. Logged-in writes with a missing or mismatched CSRF cookie/header return 403. New feedback takes created_by from the server-side session principal; request JSON cannot choose its author. The health check remains public.

The frontend uses relative /api URLs so the browser and Angular work through the same address in both development and Docker. See [Angular XSRF protection](https://angular.dev/best-practices/security#httpclient-xsrfcsrf-security) and [Spring Security SPA CSRF configuration](https://docs.spring.io/spring-security/reference/6.5/servlet/exploits/csrf.html#csrf-integration-javascript-spa).

For HTTPS deployments, set SESSION_COOKIE_SECURE=true. Local HTTP development uses false. Sessions are stored in the backend's memory, so restarting it logs users out.

## API

| Method | Endpoint | Purpose |
| --- | --- | --- |
| POST | /api/auth/signup | Create an account and café from JSON email/password/cafeName; return 201 or 409 for duplicate email |
| POST | /api/auth/login | Log in using form-encoded email/password; return account details or a generic 401 |
| POST | /api/auth/logout | Invalidate the session and return 204 |
| GET | /api/auth/me | Return the current account, or 401 if not logged in |
| POST | /api/auth/invitation | Preview a valid invitation from JSON token; public with CSRF |
| POST | /api/invitations | Owner-only: create an invitation from JSON email; return the link once |
| POST | /api/invitations/accept | Signed-in existing account: accept JSON token and join as MEMBER; return 204 |
| GET | /api/membership | Return the current café membership and role |
| GET | /api/auth/csrf | Set the XSRF-TOKEN cookie and return 204 |
| GET | /api/feedback | List feedback and monthly usage |
| GET | /api/feedback/{id} | Fetch one entry; return 404 when missing |
| POST | /api/feedback | Save feedback |
| PATCH | /api/feedback/{id}/category | Change or clear an existing entry category within the current café |
| GET | /api/reports/weekly | Database counts for the week containing optional date=YYYY-MM-DD |
| GET | /api/team | List current café members, role and café name |
| DELETE | /api/team/{userId} | Owner-only: remove a member from the current café |
| GET | /api/options | List allowed sources and categories |
| GET | /api/health | Check backend and database through the frontend proxy |

## Tests and continuous integration

Run the backend tests with Docker Desktop running:

```bash
cd backend
mvn verify
```

Testcontainers starts a separate disposable PostgreSQL database.

Build the frontend:

```bash
cd frontend
npm ci
npm run build
```

GitHub Actions runs backend tests against PostgreSQL, builds Angular, and tests signup, login, current-user lookup, feedback and logout through the Docker services on every push and pull request.

See the [GitHub checks](https://github.com/mayataji3-star/feedback_app/actions/workflows/ci.yml) for results.

## Architecture and scope

See ARCHITECTURE.md for the request flow and database design.

The app supports accounts, session login and feedback entry/listing within the signed-in user's café. The backend fills feedback.created_by from the authenticated session, and existing comments may have no author. Owners can create staff invitation links and remove members. Both roles can view their café team and categorise feedback. AI summaries and simulated billing are planned for later stages.

## Stop the application

```bash
docker compose stop
```

The database volume preserves saved feedback.

## Staff invitations

An owner can open Team and invitations from the feedback page, then use Invite staff to enter a staff email and create a link. Copy the link and send it manually; the app does not send email. Only an OWNER may create invitations, and the backend reads the owner's current membership to select the café. Accounts with a current membership are rejected (409), including those in another café. A removed member with no membership can receive a new invitation.

Links use /signup#invite=TOKEN and expire exactly seven days after creation. Angular builds the full link using the current website address, including its port. On localhost, the link works only on the same computer; a shared deployment needs its own reachable address. The fragment keeps the token out of normal HTTP URL/access logs. Links are private and should only be sent to the invited person. The owner can copy the raw link from its creation response; it is not retrievable later from the database.

For a new account, open the link while logged out. Sign-up shows the café being joined, prefills the invited email and omits the café-name field. The server checks that email case-insensitively. Successful signup creates a MEMBER account in that café; it does not create another café or owner. Normal signup without an invitation still creates a café and OWNER.

The server generates a 32-byte SecureRandom token and stores only its SHA-256 hash. Creation and preview responses use Cache-Control: no-store. Preview sends the token in a CSRF-protected POST body to /api/auth/invitation, rather than an HTTP URL. Signup sends invitationToken to /api/auth/signup. Invalid, expired or used tokens are rejected without falling back to normal owner signup.

A returning member opens a new invitation, logs in with their existing email and password, and clicks **Accept invitation**. The link is kept through login; an already signed-in matching account can accept directly. A different signed-in account must log out first. Acceptance restores only the MEMBER membership, keeping the same account, password and old feedback author links. Creating or previewing an invitation does not restore access.

The acceptance endpoint takes identity from the session and checks the invited email and current membership again. If the account joined any café after the invitation was created, acceptance returns 409 without consuming the link or changing that membership. This prevents an invitation from moving someone between cafés or adding a second membership.

Acceptance locks the invitation row, creates the new account or reuses the authenticated existing one, inserts the MEMBER record, and sets used_at in one transaction. Returning-account acceptance also locks the user row so competing invitations cannot join two cafés. Failed acceptance rolls back all changes; concurrent acceptance allows one success only. Expiry is checked again at consumption. All original V1–V4 migrations remain unchanged, and no new database settings are required.

## Owner and member permissions

| Action | OWNER | MEMBER |
| --- | --- | --- |
| Add, view and categorise café feedback | Yes | Yes |
| View the café team | Yes | Yes |
| Create staff invitations | Yes | No |
| Remove a member | Yes | No |

The feedback page shows the café name, signed-in email and current role. Team and invitations opens /team. Owners see Remove controls beside MEMBER accounts and the invitation form; the owner row cannot be removed. A confirmation explains that removal takes access away immediately.

The backend independently checks every permission using the current database membership. Members receive 403 for invite or removal attempts, regardless of visible buttons. Self-removal by an owner returns 409. Removing a nonexistent member or someone from another café returns 404. Removal deletes only the membership: the account and feedback author references remain. A removed member's next café request returns 403 even with the same login session. They can still log out.

Both roles can change a saved entry's category using its dropdown. PATCH /api/feedback/{id}/category accepts a fixed category value or null for Uncategorized, requires CSRF and restricts the update to the current café. It preserves the author, creation time and monthly entry count; another café's entry returns 404. Backend role, self-removal, isolation, CSRF and retained-session removal tests run with mvn verify.

## Weekly feedback report

Open Weekly report from the feedback or team page. Select any date and choose Show week. The server selects the Sunday through Saturday containing that date in Asia/Amman; without a date the API uses the current week in that timezone.

GET /api/reports/weekly returns the café name, role, weekStart, weekEnd, timeZone, totalComments, categories and sources. SQL COUNT(*) groups saved feedback by category and source within the café derived from the current server-side membership. All defined categories and sources are included with zero counts where needed; feedback with no category appears as Uncategorized. Totals are summed from these database counts, with no AI requests or AI-generated numbers.

The time filter includes Sunday at local midnight and excludes the next Sunday at local midnight. Local timezone rules determine both instants, including historical daylight-saving changes. Each report is read from a consistent database snapshot. Counts refer to saved feedback creation times and the current saved categories.

Owners and members have the same reporting access. Anonymous requests return 401; removed members return 403 even with an existing session. Browser café parameters cannot select a different café. Empty weeks show zero, and failed requests show a retry action without stale counts. No new settings or database migrations are required.
