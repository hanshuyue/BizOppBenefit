ALTER TABLE custom_module ADD COLUMN permissions_json TEXT NULL;
ALTER TABLE app_user ADD COLUMN module_role_confirmed BOOLEAN NOT NULL DEFAULT TRUE;
UPDATE app_user SET module_role_confirmed=FALSE
WHERE role<>'ADMIN' AND id IN (SELECT user_id FROM user_account_event WHERE event_type='SELF_REGISTERED')
AND id NOT IN (SELECT user_id FROM user_role_change);
