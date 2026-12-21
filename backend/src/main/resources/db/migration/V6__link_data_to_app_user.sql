-- From now on the user id of every request comes from a login token, so it always names an app_user row. These foreign
-- keys make the database guarantee it.

-- Between V5 and this version the X-User-Id header could still name any number. Adding a foreign key fails as soon as
-- one row has no matching user, so those numbers get a placeholder account that cannot log in, exactly as in V5.
-- NO_AUTO_VALUE_ON_ZERO: without it MySQL would store a user 0 under a new, generated id. UUID() keeps the unique
-- email free of clashes with anything already stored.
SET @saved_sql_mode = @@SESSION.sql_mode;
SET SESSION sql_mode = CONCAT(@@SESSION.sql_mode, ',NO_AUTO_VALUE_ON_ZERO');

INSERT INTO app_user (id, email)
SELECT ids.user_id, CONCAT('legacy-user-', ids.user_id, '-', UUID(), '@mealmind.invalid')
FROM (
    SELECT owner_user_id AS user_id FROM meal_item
    UNION SELECT user_id FROM session_state
    UNION SELECT user_id FROM recommend_feedback
    UNION SELECT user_id FROM diet_request_trace
) AS ids
WHERE ids.user_id IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM app_user u WHERE u.id = ids.user_id);

SET SESSION sql_mode = @saved_sql_mode;

-- The columns already have the type of app_user.id (signed BIGINT) and an index that starts with them, which InnoDB
-- needs. owner_user_id stays NULL for public meals; a foreign key ignores NULL. The default ON DELETE RESTRICT means
-- an account that owns data cannot be deleted by accident.
ALTER TABLE meal_item
    ADD CONSTRAINT fk_meal_item_owner FOREIGN KEY (owner_user_id) REFERENCES app_user (id);

ALTER TABLE session_state
    ADD CONSTRAINT fk_session_state_user FOREIGN KEY (user_id) REFERENCES app_user (id);

ALTER TABLE recommend_feedback
    ADD CONSTRAINT fk_recommend_feedback_user FOREIGN KEY (user_id) REFERENCES app_user (id);

-- diet_request_trace gets none on purpose: it is an audit log, and writing or keeping it must not depend on the
-- account still being there.
