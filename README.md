# Café Feedback Board

A web app for café staff to save customer feedback and view it in one place.

[![Stage 1 checks](https://github.com/mayataji3-star/feedback_app/actions/workflows/ci.yml/badge.svg)](https://github.com/mayataji3-star/feedback_app/actions/workflows/ci.yml)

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

## API

| Method | Endpoint | Purpose |
| --- | --- | --- |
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

GitHub Actions runs backend tests against PostgreSQL, builds Angular, and tests the Docker services together on every push and pull request.

See the [GitHub checks](https://github.com/mayataji3-star/feedback_app/actions/workflows/ci.yml) for results.

## Architecture and scope

See ARCHITECTURE.md for the request flow and database design.

Stage 1 implements feedback entry and listing for a sample café. Login, organisation permissions, AI summaries and simulated billing are planned for later stages.

## Stop the application

```bash
docker compose stop
```

The database volume preserves saved feedback.