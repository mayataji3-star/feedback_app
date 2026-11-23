# Café Feedback Board

## Stage 1 Step 2

This starter runs Angular, Spring Boot on Java 21, and PostgreSQL on your computer. Flyway applies the first versioned database migration when Spring Boot starts.

### Run on Windows

1. Open Docker Desktop and wait for its engine to start.
2. Extract the ZIP. Open the `cafe-feedback-stage-1` folder in VS Code. The folder should contain `compose.yaml`.
3. Open **Terminal → New Terminal** and run:

   ```powershell
   docker compose up
   ```

   The first run downloads images and builds the frontend and backend.

4. Open [the starter page](http://localhost:4200). Click **Check backend and database health**. When both are ready, it should show `{"status":"UP"}`. If the page or health check is still starting, wait for Spring Boot to finish starting in the terminal and refresh.
5. To stop the app, press **Ctrl+C** in the terminal. Run `docker compose down` to remove the containers. The database volume keeps its data.

If port 4200 is already in use, change the first `4200` in `compose.yaml` to `4201` and use that port in your browser.

### Where things live

- `frontend/src/main.ts` contains the Angular starter page.
- `frontend/nginx.conf` serves the page and forwards the health check to Spring Boot. The health check includes the database connection.
- `backend/pom.xml` lists the Java dependencies Maven builds with.
- `backend/src/main/resources/db/migration/V1__create_cafes.sql` defines the first database table. Add a new numbered migration for future schema changes.
- `compose.yaml` starts the three services. The database and backend are reachable within Compose, and the frontend is bound to localhost. The default password is for this local starter. You can set `POSTGRES_PASSWORD` in a local `.env` before the first run.

Step 3 adds the feedback form and saved list. The local data in this starter is for development.
