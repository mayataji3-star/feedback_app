# Café Feedback Board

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

## Checks and remaining Stage 1 handover

Run Java validation and service tests:

    cd backend
    mvn test

Build the Angular page:

    cd frontend
    npm.cmd run build

The Java tests exercise validation, fixed choices, monthly boundaries, rejection at the cap, and safe retries using mocked database access. The full Stage 1 handover still needs a real PostgreSQL integration test, GitHub Actions, and a clean-folder run on the target computer.

If startup fails, keep the terminal open and copy its final error. Check that Docker is running and that ports 5432, 8080 and 4200 are available. A backend error should be resolved before testing the form.

To stop the learning workflow, press Ctrl+C in each code terminal. To stop Docker services, run docker compose stop in the project root. The named database volume stores comments across restarts.

## Validation of this package

The Angular production build and nine Java controller/service/date tests passed during preparation. The page was checked on desktop and mobile with simulated API responses. Docker is unavailable in the preparation workspace, so the combined Docker/PostgreSQL flow and Windows launchers require verification on the target laptop.
