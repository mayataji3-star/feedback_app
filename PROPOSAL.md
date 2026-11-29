# SaaS Stage 1 Proposal — Café Feedback Board

## Product and users

I propose building a web app for independent cafés to collect customer feedback from reviews, messages, and in-person conversations. Staff can enter comments in one place, and owners can review recurring issues to decide what to fix first. For example, several comments about long weekend waits could prompt the owner to review staffing during busy hours.

## Business accounts, roles, and plans

Each business has its own workspace. A café's team can only see that café's feedback. The backend will check which workspace the signed-in user belongs to before reading or saving its data.

- **Owner** — Manages team members and the plan, and can add, view, and categorize feedback.
- **Member** — Can add, view, and categorize feedback for their business.
- **Free plan** — Up to 50 new feedback entries per month.
- **Paid plan** — Up to 500 new feedback entries per month. Payments will be simulated.

## What the database will store

PostgreSQL will store businesses and their plans, user accounts, workspace memberships and roles, and feedback entries. Each feedback entry belongs to a business and includes the comment, its source, the date it was added, and an optional category.

## AI feature for Stage 4

I propose using Groq with the `openai/gpt-oss-20b` model to group a week’s comments by recurring theme and draft a short summary for the owner. For example, it could group comments about slow service and show which entries support that theme. Owners can check the original comments and correct the suggested themes. If the AI is unavailable, staff can still save, read, and categorize feedback manually. A Spring Boot service will call Groq using an API key stored in an environment variable.

## First feature for Stage 1

I will build one page where a user can add a feedback comment with its source and see it in a list. Angular will send the comment to a Spring Boot API, which will reject blank comments and save valid ones in PostgreSQL. The saved comment will appear in the list and still be there after refreshing the page. The demo will use one sample café. Docker Compose will run the app locally.
