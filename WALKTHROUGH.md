# Understand the Stage 1 project

This guide is for practice. The trainer asks you to explain the project without notes. Using ChatGPT is allowed, but you need to understand the files you submit.

## What the page does

A staff member copies a customer's comment into the form and chooses where it came from. The page sends it to Java. Java checks it, saves it in PostgreSQL, and sends the saved comment back. Angular reloads the list. Refreshing the browser does not delete the comment because PostgreSQL stores it separately from the page.

## The tools

| Tool | Its job here |
| --- | --- |
| VS Code | Editor where you read and change files |
| Git | Records changes on your computer |
| GitHub | Stores your repository online and runs the checks |
| Node and npm | Run Angular's development tools and install frontend packages |
| Angular and TypeScript | Build the page and handle the form |
| Java JDK 21 | Compiles and runs the backend |
| Spring Boot | Starts the Java web server and handles HTTP requests |
| Maven | Downloads Java dependencies, compiles, tests and builds the JAR |
| PostgreSQL | Stores cafés and feedback in tables |
| Flyway | Applies numbered SQL changes once, in order |
| Docker Compose | Starts the database, Java and nginx containers together |
| nginx | Serves the built Angular files and forwards API requests to Java |
| Testcontainers | Starts a disposable PostgreSQL database for local automated tests |
| GitHub Actions | Runs the tests and build automatically after a push |

## Follow one save

1. `frontend/src/app.html` is the visible form. Its submit event calls `save()` in `frontend/src/main.ts`.
2. `save()` uses HttpClient to POST JSON to `/api/feedback`. JSON is the text format used to send the comment, source, category and request ID.
3. The Angular development proxy, or nginx in Docker, forwards `/api` to Spring Boot.
4. `FeedbackController` receives the POST. `FeedbackRequest` checks required values and the 2,000-character limit. Java enums reject sources or categories outside the fixed lists.
5. `FeedbackService` chooses the sample café on the server. The browser cannot choose a different café by sending a café ID.
6. The service starts a database transaction and locks the café row. A transaction commits all changes together; if it fails, changes roll back. The lock makes simultaneous submissions take turns when checking the limit.
7. A reused request ID with identical content returns the earlier entry. Different content with that ID returns HTTP 409. This avoids duplicate saves when retrying a failed network request.
8. The service counts this month's entries using Asia/Amman calendar boundaries. Once there are 50, a new entry gets HTTP 409. The month resets at local midnight on its first day; older entries remain visible.
9. The INSERT creates a row and PostgreSQL generates its ID. Java returns the saved record with HTTP 201.
10. Angular clears the form and GETs the saved list again. GET `/api/feedback/{id}` returns one record, or HTTP 404 when it is missing.

## Why the database has these rules

`cafes` identifies businesses. `feedback.cafe_id` connects each comment to one café. Stage 1 has one sample café; this foreign key prepares the data model for later stages, but does not replace future login and permissions.

- Primary keys uniquely identify rows.
- The café foreign key prevents feedback from referring to a nonexistent café.
- NOT NULL requires essential values.
- CHECK constraints reject blank comments and unlisted sources/categories even if someone bypasses Java.
- The optional category may be NULL, meaning uncategorized.
- UNIQUE(cafe_id, request_id) prevents duplicate request IDs within a café.
- TIMESTAMPTZ stores an instant; the app displays it in Jordan time.
- The café/date index helps find and sort a café's comments.
- A partial unique index allows only one sample café marker.

V1 creates cafés. V2 adds the sample marker and feedback table. Flyway records which scripts ran in `flyway_schema_history`. Without migrations, different computers could have different schemas. Do not edit a migration already applied; create a new numbered migration.

## Configuration and passwords

Compose reads the database password from POSTGRES_PASSWORD, with a documented local-development default. Spring Boot reads datasource environment variables, also with local defaults. Real private values belong in environment variables or an ignored `.env`, never in committed files. Changing POSTGRES_PASSWORD does not automatically change a password in an existing database volume.

## Explain the tests

- `FeedbackControllerTest`: rejects invalid HTTP inputs and maps service errors.
- `MonthlyWindowTest`: checks Jordan midnight/month/year boundaries.
- `FeedbackServiceTest`: checks cap rejection and safe retries using a mocked database.
- `FeedbackIntegrationTest`: starts the real application against a separate PostgreSQL 17 database, runs Flyway, and checks saving/reading, validation, missing IDs, database constraints, the monthly cap, Jordan boundaries, duplicate retries, café filtering and concurrent saves.
- GitHub's Docker smoke job builds all containers and checks the nginx → Java → database path from a clean checkout.

A mock is a pretend dependency for a focused test. The integration test uses a real database to catch SQL, schema and transaction mistakes that mocks cannot find.

## Five-minute demonstration

Open the app, show the health status, save a comment, reload the page, and point to its source/category and monthly counter. Then show the controller, service, migrations, one validation test and one real database test. Show the green GitHub Actions run for the commit you are submitting. Be candid about using AI and any concepts you still need help learning.
