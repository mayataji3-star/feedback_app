CREATE TABLE users (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    email VARCHAR(254) NOT NULL
        CHECK (email = btrim(email) AND email ~ '[^[:space:]]'),
    password_hash VARCHAR(255) NOT NULL
        CHECK (password_hash ~ '^\$2[aby]\$[0-9]{2}\$[./A-Za-z0-9]{53}$'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX users_email_case_insensitive_unique ON users (lower(email));

ALTER TABLE feedback ADD COLUMN created_by BIGINT REFERENCES users(id);
CREATE INDEX feedback_created_by ON feedback (created_by);
