ALTER TABLE opportunity ALTER COLUMN business_status SET DEFAULT '跟进';
UPDATE opportunity SET business_status = CASE business_status WHEN '搁置' THEN '暂停' WHEN '进行中' THEN '跟进' WHEN '跟进中' THEN '跟进' ELSE business_status END WHERE business_status IN ('搁置','进行中','跟进中');
