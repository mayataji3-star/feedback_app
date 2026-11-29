# Café Feedback Board

## Update your existing repository

Copy the contents of this package's `cafe-feedback-stage-1` folder into your existing project folder, replacing matching files. Keep your existing `.git` folder and local `.env`; neither is included in the download. This keeps your existing repository and history. Do not delete the database volume or create another repository.

## Start on Windows

This package implements the Stage 1 feedback form and saved list for one sample café.

1. Open Docker Desktop and wait for **Engine running**.
2. Extract the entire ZIP to a new folder. Keep all files together.
3. Stop your old Angular and Java terminals with **Ctrl+C** so ports 4200 and 8080 are free.
4. Double-click **START_HERE.cmd**. It starts PostgreSQL in Docker and opens separate backend and frontend terminals, following the trainer's learning workflow.
5. Wait for **Started CafeFeedbackApplication** in the Java window and the **Local** URL in the Angular window. The first run downloads libraries and may take several minutes.
6. Open **http://localhost:4200**.
7. Enter a comment, choose its source, optionally choose a category, and click **Save feedback**.
8. Refresh the browser. The comment should still appear.

Java JDK 21, Maven, Node and npm must be available in PATH. Angular 22 supports Node 24.15+ within the 24.x series, or Node 26.x. Node 26.13.1, already installed on Maya's machine, is supported.

For one Docker command, double-click **RUN_WITH_DOCKER.cmd**. This runs docker compose up --build -d, which builds and starts all three services in Docker. It needs Docker Desktop and internet access for the first build. It uses the same local database volume as the learning workflow. To switch to the learning workflow after running everything in Docker, run docker compose stop backend frontend first.

## Existing Step 2 database

The Compose project name remains cafe-feedback-stage-1, matching the earlier starter's default. Docker uses the existing named feedback_data volume on this computer when it belongs to that Compose project. The unchanged V1__create_cafes.sql stays in place. On backend startup, Flyway applies V2__create_feedback.sql, which adds the sample café and feedback table. New comments are saved for the sample café marked is_demo.

## Manual learning workflow

Run these in separate VS Code terminals from the project root.

Database:

    docker compose up -d --wait database

Backend:

    cd backend
    mvn spring-boot:run

Angular:

    cd frontend
    npm.cmd ci
    npm.cmd start

The backend defaults to localhost port 5432, database cafe_feedback, user cafe_app and local development password cafe_local_dev. If you already changed the database password, set SPRING_DATASOURCE_PASSWORD in the backend terminal and POSTGRES_PASSWORD in your local .env to the existing value. The .env file is ignored by Git. Initial database credentials are set when its volume is first created.

Check the backend at http://localhost:8080/actuator/health in the learning workflow. Check the complete app at http://localhost:4200/api/health in either workflow.

## Feature behaviour

- Accepts comments of up to 2,000 characters, rejects blank comments and removes surrounding whitespace.
- Requires a source from Google Review, WhatsApp, In Person and Other.
- Accepts an optional category from Service, Food & Drinks, Pricing, Cleanliness and Other.
- Checks choices in Java and with database constraints.
- Lists saved comments newest first, including their source, category and Jordan timestamp.
- Allows 50 saved entries per café per calendar month in Asia/Amman. The backend returns HTTP 409 for entry 51. Counts reset at midnight on the first day of the next month. Earlier comments remain visible.
- Locks the café row during a save transaction so concurrent requests cannot bypass the cap.
- Uses a request UUID to avoid saving an unchanged retry twice after a network failure.

This package is the Stage 1 sample-café feature. User accounts and organisation permissions are scheduled for later stages. The proposal also plans a paid plan and AI summaries for later work.

## Backend API

| Method and path | Purpose |
| --- | --- |
| GET /api/feedback | Fetch the café name, saved entries, monthly usage, limit and reset date |
| GET /api/feedback/{id} | Fetch one sample-café entry, or return 404 if unavailable |
| GET /api/options | Fetch backend-defined source and category lists |
| POST /api/feedback | Save a comment and return its saved record |
| GET /actuator/health | Check backend and database health directly |

Example POST body:

    {
      "comment": "Friendly staff and a long wait.",
      "source": "IN_PERSON",
      "category": "SERVICE",
      "requestId": "d0652e52-f827-4f6b-aa53-d4b621bf4586"
    }

Use a new UUID for a new entry. Reuse the same UUID only to retry the same content.

## Code walkthrough

1. frontend/src/main.ts loads the board and options, sends form values, and displays errors.
2. frontend/src/app.html defines the form and list. app.css styles them.
3. frontend/proxy.conf.json forwards development requests to Java. frontend/nginx.conf does the same in Docker.
4. FeedbackController.java receives GET and POST requests.
5. FeedbackRequest.java validates required fields and size. Java enums define allowed choices.
6. FeedbackService.java loads the sample café, checks monthly usage and saves within a transaction.
7. MonthlyWindow.java calculates the current month in Jordan time.
8. V2__create_feedback.sql defines keys, allowed values and indexes. Flyway applies migrations on startup.

## Tests and automation

Run Java validation and service tests:

    cd backend
    mvn verify

Build the Angular page:

    cd frontend
    npm.cmd run build

There are 19 Java tests: 9 controller/service/date tests and 10 integration tests against real PostgreSQL 17. Docker Desktop must be running when you run `mvn verify`: Testcontainers starts a separate temporary database automatically. It does not use or clear your normal feedback database. You can also double-click CHECK_STAGE_1.cmd to run the Java tests and Angular build together.

For CI or an isolated PostgreSQL installation, the integration tests accept TEST_DATABASE_URL, TEST_DATABASE_USERNAME and TEST_DATABASE_PASSWORD. The URL must end in a database name ending in `_test`. Tests delete fixture data in that database; never point them at a database containing work you want to keep.

`.github/workflows/ci.yml` runs on every push and pull request. It runs the Java tests with PostgreSQL 17, builds Angular, and starts all three Docker services from a clean checkout to test health and save/read through nginx. Docker image builds skip tests because their build containers cannot start Testcontainers; the separate backend CI job runs the complete test suite.

After pushing, open your repository's **Actions** tab. Wait until **Stage 1 checks** shows a green tick for the latest commit. A workflow file alone does not prove that a GitHub run passed.

If startup fails, keep the terminal open and copy its final error. Check that Docker is running and that ports 5432, 8080 and 4200 are available. A backend error should be resolved before testing the form.

To stop the learning workflow, press Ctrl+C in each code terminal. To stop Docker services, run docker compose stop in the project root. The named database volume stores comments across restarts.

## Submission checklist

1. Keep this project in your existing feedback_app repository. The launchers and documentation belong in Git.
2. Run the app, save one comment, then reload the page and confirm it remains.
3. In VS Code Source Control, review and commit the changed and new source files, including `.github/workflows/ci.yml`. Do not add node_modules, target, dist, `.env` or passwords; .gitignore excludes generated files and local configuration.
4. Push to your existing GitHub repository. In a terminal, `git status` should report a clean working tree; `git fetch` followed by `git status -sb` should show no commits ahead of your remote branch.
5. Check that **Stage 1 checks** is green for your latest commit in GitHub Actions. Resolve a red check before sending.
6. As required by the assignment, clone the pushed repository into an empty folder, follow this README, and save/reload a comment. Avoid running the old copy at the same time because it uses the same ports.
7. Send the trainer your repository link and latest successful Actions run. Read WALKTHROUGH.md and practise explaining the code yourself; that part cannot be completed by a generated file.

## Validation and scope

During preparation, 19 Java tests passed with PostgreSQL 17.12, including real Flyway migrations, HTTP/API persistence, invalid inputs, missing records, schema constraints, Jordan calendar boundaries, café filtering, duplicate retries and concurrent submissions at the limit. Angular's production build passed. Further reproducible checks are recorded in VALIDATION.md.

The GitHub Actions workflow includes a clean-checkout Docker smoke test. Its result must be checked after you push. The Windows launchers should be checked on your Windows laptop. This is the complete **Stage 1 implementation** for one sample café. Login, customer workspaces, roles, AI summaries and paid plans belong to later stages in the trainer's assignment.
