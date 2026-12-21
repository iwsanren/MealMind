-- app_user: login accounts. Named app_user because USER is a reserved word / function name in many SQL dialects.
-- email is stored trimmed and lower-cased (AuthService does that). The binary collation makes the unique key compare
-- exactly those characters: the default utf8mb4 collation would also treat accented and plain letters as equal.
-- password_hash is a BCrypt hash, never the password. NULL means "this account cannot log in".
CREATE TABLE app_user (
                           id            BIGINT       NOT NULL AUTO_INCREMENT,
                           email         VARCHAR(254) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
                           password_hash VARCHAR(100) NULL DEFAULT NULL,
                           created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
                           updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                           PRIMARY KEY (id),
                           UNIQUE KEY uk_app_user_email (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Before this table existed, a user was only a number in the X-User-Id header. Every number that already owns data
-- gets a placeholder account without a password. This reserves the id: otherwise the first people to register would
-- be given ids 1, 2, ... and would silently inherit somebody else's meals, sessions, feedback and traces.
-- Id 1 is always reserved because the V1 seed data and the header default use it. .invalid is a reserved top-level
-- domain (RFC 2606), so these addresses can never belong to a real person.
-- Foreign keys are deliberately not added here: the header may still name any number until the API takes the user from
-- the token, and a constraint would turn those requests into errors.
INSERT INTO app_user (id, email)
SELECT ids.user_id, CONCAT('legacy-user-', ids.user_id, '@mealmind.invalid')
FROM (
    SELECT 1 AS user_id
    UNION SELECT owner_user_id FROM meal_item
    UNION SELECT user_id FROM session_state
    UNION SELECT user_id FROM recommend_feedback
    UNION SELECT user_id FROM diet_request_trace
) AS ids
WHERE ids.user_id > 0;
