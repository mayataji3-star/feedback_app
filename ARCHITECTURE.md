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

The service selects the sample café server-side, locks its row and checks for an earlier save with the same request ID. It counts entries in the current Jordan calendar month and rejects a new save once the count reaches 50. A successful transaction inserts the entry and returns its fields. The UI refreshes its list and monthly count. The café lock makes concurrent submissions wait their turn, and the unique request ID avoids duplicate entries on an unchanged retry.

Flyway creates the tables using versioned SQL. Feedback has a primary key, a café foreign key, fixed-choice constraints, a nonblank comment constraint, and a unique café/request pair. A café/date index supports the monthly count and newest-first list. Backend credentials come from environment variables or the local development defaults.

The health link uses /api/health, forwarded to Spring Boot's /actuator/health. Angular's development proxy forwards this request in the learning workflow. In Docker, nginx does that forwarding.
