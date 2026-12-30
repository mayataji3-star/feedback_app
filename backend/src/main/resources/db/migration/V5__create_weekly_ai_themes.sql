CREATE TABLE weekly_summaries (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    cafe_id BIGINT NOT NULL REFERENCES cafes(id) ON DELETE CASCADE,
    week_start DATE NOT NULL CHECK (extract(dow FROM week_start) = 0),
    overall_summary VARCHAR(750) NOT NULL CHECK (btrim(overall_summary) <> ''),
    generated_by BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    generated_at TIMESTAMPTZ NOT NULL,
    input_fingerprint VARCHAR(64) NOT NULL CHECK (input_fingerprint ~ '^[0-9a-f]{64}$'),
    comment_count INTEGER NOT NULL CHECK (comment_count >= 5),
    revision UUID NOT NULL,
    UNIQUE(cafe_id, week_start)
);
CREATE TABLE summary_themes (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    summary_id BIGINT NOT NULL REFERENCES weekly_summaries(id) ON DELETE CASCADE,
    position INTEGER NOT NULL CHECK (position BETWEEN 0 AND 4),
    title VARCHAR(80) NOT NULL CHECK (btrim(title) <> ''),
    explanation VARCHAR(320) NOT NULL CHECK (btrim(explanation) <> ''),
    renamed BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE(summary_id, position)
);
CREATE TABLE theme_comments (
    theme_id BIGINT NOT NULL REFERENCES summary_themes(id) ON DELETE CASCADE,
    feedback_id BIGINT NOT NULL REFERENCES feedback(id) ON DELETE CASCADE,
    PRIMARY KEY(theme_id, feedback_id)
);
