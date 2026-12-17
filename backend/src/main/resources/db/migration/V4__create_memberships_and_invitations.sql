-- Preserve the former shared board as a real cafe. No users or feedback are deleted.
CREATE TABLE memberships (
    user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    cafe_id BIGINT NOT NULL REFERENCES cafes(id),
    role VARCHAR(10) NOT NULL CHECK (role IN ('OWNER', 'MEMBER')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX memberships_cafe ON memberships (cafe_id);
CREATE UNIQUE INDEX memberships_one_owner_per_cafe ON memberships (cafe_id) WHERE role = 'OWNER';

-- Existing accounts shared this board; retain that access relationship.
-- The oldest account becomes owner; account ID breaks creation-time ties.
INSERT INTO memberships (user_id, cafe_id, role)
SELECT u.id, c.id,
       CASE WHEN row_number() OVER (ORDER BY u.created_at, u.id) = 1 THEN 'OWNER' ELSE 'MEMBER' END
FROM users u CROSS JOIN cafes c WHERE c.is_demo = TRUE;

UPDATE cafes SET name = 'Existing Cafe' WHERE is_demo = TRUE;
ALTER TABLE cafes DROP COLUMN is_demo;

CREATE TABLE invitations (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    cafe_id BIGINT NOT NULL REFERENCES cafes(id),
    email VARCHAR(254) NOT NULL
        CHECK (email = lower(btrim(email)) AND email ~ '[^[:space:]]'),
    -- SHA-256 of a cryptographically random token; never persist the raw link token.
    token_hash VARCHAR(64) NOT NULL UNIQUE CHECK (token_hash ~ '^[0-9a-f]{64}$'),
    invited_by BIGINT NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ NOT NULL DEFAULT (CURRENT_TIMESTAMP + INTERVAL '168 hours'),
    used_at TIMESTAMPTZ,
    CHECK (expires_at = created_at + INTERVAL '168 hours'),
    CHECK (used_at IS NULL OR (used_at >= created_at AND used_at < expires_at))
);
CREATE INDEX invitations_cafe ON invitations (cafe_id);
