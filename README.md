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

- Add and list feedback for one sample café.
- Reject blank comments and comments over 2,000 characters.
- Require a source from a fixed backend-defined list.
- Allow an optional category from a fixed list.
- Display saved feedback newest first.
- Keep saved feedback after refreshing or restarting.
- Allow 50 new entries per calendar month in Asia/Amman.
- Reject entry 51 with HTTP 409 while keeping existing entries readable.
- Prevent unchanged retries from creating duplicate entries.

## Accounts and sessions

Choose **Sign up**, enter an email and a password of at least 12 characters, then log in. Email matching ignores letter case. Passwords are stored as BCrypt hashes; passwords longer than 72 UTF-8 bytes are rejected.

Spring Security authenticates requests with an HttpOnly JSESSIONID session cookie. The browser sends it automatically to the same address as the frontend. Sessions expire after 30 minutes of inactivity. Log out invalidates the session and deletes its cookie. Current-user responses contain only the account ID, email and creation date.

Angular gets a CSRF token from GET /api/auth/csrf and sends it in the returned header on POST requests, including signup, login and logout. It obtains a fresh token after login and logout. Keep CSRF protection enabled when using session cookies.

For HTTPS deployments, set SESSION_COOKIE_SECURE=true. Local HTTP development uses false. Sessions are stored in the backend's memory, so restarting it logs users out.

## API

| Method | Endpoint | Purpose |
| --- | --- | --- |
| POST | /api/auth/signup | Create an account from JSON email/password; return 201 or 409 for duplicate email |
| POST | /api/auth/login | Log in using form-encoded email/password; return account details or a generic 401 |
| POST | /api/auth/logout | Invalidate the session and return 204 |
| GET | /api/auth/me | Return the current account, or 401 if not logged in |
| GET | /api/auth/csrf | Obtain the CSRF token and header name |
| GET | /api/feedback | List feedback and monthly usage |
| GET | /api/feedback/{id} | Fetch one entry; return 404 when missing |
| POST | /api/feedback | Save feedback |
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

The app supports accounts, session login and feedback entry/listing for one shared sample café. The backend fills feedback.created_by from the authenticated session, and existing comments may have no author. Organisation permissions, separate customer workspaces, AI summaries and simulated billing are planned for later stages.

## Stop the application

```bash
docker compose stop
```

The database volume preserves saved feedback.
