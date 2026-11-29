ALTER TABLE cafes ADD COLUMN is_demo BOOLEAN NOT NULL DEFAULT FALSE;
CREATE UNIQUE INDEX cafes_one_demo ON cafes (is_demo) WHERE is_demo;
INSERT INTO cafes (name, is_demo) VALUES ('Demo Café', TRUE);

CREATE TABLE feedback (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    cafe_id BIGINT NOT NULL REFERENCES cafes(id),
    request_id UUID NOT NULL,
    comment VARCHAR(2000) NOT NULL CHECK (comment ~ '[^[:space:]]'),
    source VARCHAR(30) NOT NULL
        CHECK (source IN ('GOOGLE_REVIEW', 'WHATSAPP', 'IN_PERSON', 'OTHER')),
    category VARCHAR(30)
        CHECK (category IN ('SERVICE', 'FOOD_AND_DRINKS', 'PRICING', 'CLEANLINESS', 'OTHER')),
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE (cafe_id, request_id)
);
CREATE INDEX feedback_cafe_date ON feedback (cafe_id, created_at DESC, id DESC);
