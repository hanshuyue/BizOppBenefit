CREATE TABLE retired_username (
    username_lower VARCHAR(80) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    FOREIGN KEY (user_id) REFERENCES app_user(id)
);
ALTER TABLE operation_log ADD COLUMN actor_user_id BIGINT;
CREATE INDEX idx_operation_log_actor_user ON operation_log(actor_user_id);
-- Only reserve a former name when the account event and successful rename audit agree.
INSERT INTO retired_username(username_lower,user_id)
SELECT LOWER(e.actor), MIN(e.user_id) FROM user_account_event e
WHERE e.event_type='USERNAME_CHANGED'
  AND EXISTS (SELECT 1 FROM operation_log l WHERE l.actor=e.actor AND l.action='PUT'
      AND l.target=CONCAT('/api/users/',e.user_id,'/rename-and-password') AND l.result_status=200)
  AND NOT EXISTS (SELECT 1 FROM app_user u WHERE LOWER(u.username)=LOWER(e.actor))
GROUP BY LOWER(e.actor) HAVING MIN(e.user_id)=MAX(e.user_id);
-- Do not attribute failed login attempts: the supplied name is not authenticated.
UPDATE operation_log SET actor_user_id=(SELECT r.user_id FROM retired_username r WHERE r.username_lower=LOWER(operation_log.actor))
WHERE NOT (action='LOGIN' AND result_status<>200)
  AND EXISTS (SELECT 1 FROM retired_username r WHERE r.username_lower=LOWER(operation_log.actor));
