-- Keep the existing campus database, accounts and files. V3 stored retry_after in Seoul local time.
ALTER TABLE users ALTER COLUMN email VARCHAR(254) NOT NULL;
ALTER TABLE users RENAME COLUMN rejection_count TO claim_fail_count;
ALTER TABLE users RENAME COLUMN retry_after TO claim_timeout_until;
ALTER TABLE users ADD COLUMN claim_suspended TINYINT NOT NULL DEFAULT 0;
UPDATE users SET claim_timeout_until = DATEADD('HOUR', -9, claim_timeout_until) WHERE claim_timeout_until IS NOT NULL;
UPDATE users SET claim_suspended = 1, claim_timeout_until = NULL WHERE claim_fail_count >= 6;

ALTER TABLE items ALTER COLUMN occurred_at DROP NOT NULL;
ALTER TABLE items ALTER COLUMN description DROP NOT NULL;
ALTER TABLE items ALTER COLUMN place_description DROP NOT NULL;
ALTER TABLE storage_locations ALTER COLUMN opening_hours DROP NOT NULL;
ALTER TABLE item_storage ADD COLUMN released_by BIGINT REFERENCES users(id);
ALTER TABLE item_storage ADD COLUMN stored_item_id BIGINT GENERATED ALWAYS AS
    (CASE WHEN storage_status='STORED' AND released_at IS NULL THEN item_id END);
CREATE UNIQUE INDEX uq32_stored ON item_storage(stored_item_id);
ALTER TABLE return_requests ADD COLUMN previous_request_id BIGINT REFERENCES return_requests(id);
ALTER TABLE return_requests ADD COLUMN evidence_version INT NOT NULL DEFAULT 1;
ALTER TABLE return_requests ADD COLUMN active_slot TINYINT GENERATED ALWAYS AS
    (CASE WHEN status IN ('SUBMITTED','AI_PROCESSING','ADMIN_REVIEW','ADDITIONAL_INFO','APPROVED') THEN 1 END);
ALTER TABLE return_requests ADD COLUMN approved_item_id BIGINT GENERATED ALWAYS AS
    (CASE WHEN status IN ('APPROVED','COMPLETED') THEN found_item_id END);
CREATE UNIQUE INDEX uq_s08_active ON return_requests(found_item_id,requester_id,active_slot);
CREATE UNIQUE INDEX uq_s08_successor ON return_requests(previous_request_id);
CREATE UNIQUE INDEX uq32_winner ON return_requests(approved_item_id);
ALTER TABLE return_requests DROP CONSTRAINT uk_return_requests_found_requester;

ALTER TABLE return_request_history ALTER COLUMN note TEXT;
ALTER TABLE return_request_history ADD COLUMN rejection_type VARCHAR(30);
ALTER TABLE return_request_history ADD COLUMN counts_toward_limit TINYINT;
ALTER TABLE return_request_history ADD COLUMN event_type VARCHAR(32);
CREATE TABLE claim_release_history (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 user_id BIGINT NOT NULL REFERENCES users(id), admin_id BIGINT NOT NULL REFERENCES users(id),
 previous_count INT NOT NULL, previous_timeout DATETIME(6), previous_suspended TINYINT NOT NULL,
 reason VARCHAR(500) NOT NULL, released_at DATETIME(6) NOT NULL,
 CHECK(user_id<>admin_id AND previous_count>=0 AND LENGTH(TRIM(reason))>0)
);
CREATE INDEX ix33_release ON claim_release_history(user_id,released_at DESC);

ALTER TABLE item_images ADD COLUMN deleted_at DATETIME(6);
ALTER TABLE return_request_images ALTER COLUMN image_path DROP NOT NULL;
ALTER TABLE return_request_images ADD COLUMN submitted_by BIGINT REFERENCES users(id);
ALTER TABLE return_request_images ADD COLUMN submission_version INT NOT NULL DEFAULT 1;
ALTER TABLE return_request_images ADD COLUMN content_type VARCHAR(100);
ALTER TABLE return_request_images ADD COLUMN description TEXT;
UPDATE return_request_images e SET submitted_by=(SELECT requester_id FROM return_requests r WHERE r.id=e.return_request_id)
 WHERE submitted_by IS NULL;
CREATE VIEW public_images AS
 SELECT p.id AS image_id,p.item_id,p.mime_type AS content_type,p.sort_order FROM item_images p JOIN items i ON i.id=p.item_id
 WHERE i.deleted_at IS NULL AND p.deleted_at IS NULL AND p.image_type='PUBLIC'
 AND (REGEXP_LIKE(p.image_path, CONCAT('^public/items/',i.id,'/[a-f0-9]{32}[.](jpg|png|webp)$'))
 OR REGEXP_LIKE(p.image_path, '^[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}[.]jpg$'));

ALTER TABLE notifications ADD COLUMN nearby_item_id BIGINT GENERATED ALWAYS AS
 (CASE WHEN notification_type='NEARBY_CATEGORY_MATCH' THEN item_id END);
CREATE UNIQUE INDEX uq32_nearby ON notifications(user_id,nearby_item_id);
CREATE TABLE alert_subscriptions (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, user_id BIGINT NOT NULL REFERENCES users(id),
 category_id BIGINT NOT NULL REFERENCES item_categories(id),
 latitude DECIMAL(10,7) NOT NULL, longitude DECIMAL(10,7) NOT NULL,
 radius_m INT NOT NULL DEFAULT 500, is_active TINYINT NOT NULL DEFAULT 1,
 created_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_alerts_member ON alert_subscriptions(user_id,is_active,category_id);
INSERT INTO alert_subscriptions(user_id,category_id,latitude,longitude,radius_m)
 SELECT u.id,c.id,u.alert_latitude,u.alert_longitude,u.alert_radius FROM users u JOIN item_categories c
 ON LOCATE(CONCAT(',',c.id,','), CONCAT(',',u.alert_categories,',')) > 0;
ALTER TABLE users ALTER COLUMN alert_center DROP NOT NULL;
ALTER TABLE users ALTER COLUMN alert_center DROP DEFAULT;
