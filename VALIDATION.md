# Stage 1 verification — 29 November 2026

## Completed locally

- Backend Maven `verify`: 19 tests, zero failures, zero errors, zero skipped.
- Ten integration tests ran against real PostgreSQL 17.12, including Flyway from an empty schema. The database was isolated from the application data.
- Angular: clean `npm ci` and production `npm run build` succeeded.
- Copied the complete source into a temporary local Git repository, committed that verification snapshot and cloned it into a new empty folder. Repeated Maven verify and npm ci/build successfully from that clone. The user's repository history was not changed by this check.
- Started the built Spring Boot JAR and Angular development server from the clean clone against a second isolated PostgreSQL database.
- A real Chromium browser filled the form, chose source/category, saved feedback, refreshed the page and confirmed the saved comment remained and the counter showed 1 of 50. The health endpoint returned UP. No page JavaScript errors occurred. Checked the 390px mobile viewport for horizontal overflow.
- Compose and GitHub Actions files parsed as YAML.

## Checks that require the destination environment

Docker was unavailable in the preparation environment, so the actual container image builds, nginx path and default Testcontainers startup were not run here. The GitHub Actions workflow includes a Docker smoke job and PostgreSQL-backed tests. Its GitHub result is not yet observed: it runs after the updated files are pushed. The real database tests here used their isolated external-database option.

Windows launchers were prepared with CRLF line endings; execute them on the Windows laptop to confirm that machine's installation and PATH. The assignment also asks you to clone the actual pushed GitHub repository into an empty folder and follow README; the local verification clone above is not a claim that this remote step has happened.

## Scope

The Stage 1 implementation is complete: proposal, setup, first feedback feature, tests, CI configuration and documentation. Later-stage login, workspaces, roles, AI and simulated billing are not implemented. The learner's explanation during the trainer's walkthrough remains a personal requirement.
