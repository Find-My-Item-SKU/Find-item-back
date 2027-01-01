-- MySQL 8.4. Preflight existing databases with database/v32/01_preflight.sql first.
-- Fail before ALTER when DATA already violates release invariants.
DELIMITER $$
CREATE PROCEDURE guard_s32()
SQL SECURITY INVOKER
BEGIN
 IF EXISTS(SELECT found_item_id FROM return_requests WHERE status IN ('APPROVED','COMPLETED') GROUP BY found_item_id HAVING COUNT(*)>1)
 OR EXISTS(SELECT r.id FROM return_requests r LEFT JOIN return_requests p ON p.id=r.previous_request_id WHERE r.previous_request_id IS NOT NULL AND (p.id IS NULL OR p.id>=r.id OR p.requester_id<>r.requester_id OR p.found_item_id<>r.found_item_id OR p.status NOT IN ('SUPERSEDED','REJECTED')))
 OR EXISTS(SELECT item_id FROM item_storage WHERE storage_status='STORED' AND released_at IS NULL GROUP BY item_id HAVING COUNT(*)>1)
 OR EXISTS(SELECT id FROM return_request_images WHERE NULLIF(TRIM(image_path),'') IS NULL) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S32: review preflight violations before migration'; END IF;
END$$
DELIMITER ;
CALL guard_s32();
DROP PROCEDURE guard_s32;

ALTER TABLE users MODIFY email VARCHAR(254) NOT NULL;
ALTER TABLE item_categories ADD code VARCHAR(40) NULL UNIQUE,
 ADD created_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6),
 ADD updated_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6);
ALTER TABLE items MODIFY description TEXT NULL, MODIFY occurred_at DATETIME(6) NULL,
 MODIFY place_description VARCHAR(255) NULL, ADD verification_version INT UNSIGNED NOT NULL DEFAULT 1,
 ADD CONSTRAINT ck32_item_version CHECK(verification_version>0);
ALTER TABLE item_images MODIFY image_path VARCHAR(512) NOT NULL, MODIFY mime_type VARCHAR(100) NOT NULL DEFAULT 'image/jpeg',
 ADD original_filename VARCHAR(255), ADD file_size BIGINT UNSIGNED, ADD content_sha256 CHAR(64),
 ADD deleted_at DATETIME(6), ADD updated_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6);
ALTER TABLE storage_locations MODIFY public_area_label VARCHAR(500) NULL, MODIFY address VARCHAR(500) NOT NULL,
 MODIFY latitude DECIMAL(10,7) NULL, MODIFY longitude DECIMAL(10,7) NULL, MODIFY opening_hours VARCHAR(255) NULL,
 ADD pickup_instructions TEXT;
ALTER TABLE item_storage MODIFY private_pickup_note TEXT, ADD internal_slot VARCHAR(100), ADD released_by BIGINT UNSIGNED,
 ADD CONSTRAINT fk32_releaser FOREIGN KEY(released_by) REFERENCES users(id),
 ADD stored_item_id BIGINT UNSIGNED GENERATED ALWAYS AS
 (IF(storage_status='STORED' AND released_at IS NULL,item_id,NULL)) VIRTUAL,
 ADD UNIQUE KEY uq32_stored(stored_item_id);
ALTER TABLE return_requests
 ADD evidence_version INT UNSIGNED NOT NULL DEFAULT 1,
 ADD CONSTRAINT ck32_evidence CHECK(evidence_version>0),
 ADD approved_item_id BIGINT UNSIGNED GENERATED ALWAYS AS
 (IF(status IN ('APPROVED','COMPLETED'),found_item_id,NULL)) VIRTUAL,
 ADD UNIQUE KEY uq32_winner(approved_item_id),
 ADD UNIQUE KEY uq32_identity(id,found_item_id,requester_id);
ALTER TABLE return_requests ADD CONSTRAINT fk32_same_claim
 FOREIGN KEY(previous_request_id,found_item_id,requester_id)
 REFERENCES return_requests(id,found_item_id,requester_id) ON DELETE RESTRICT;
ALTER TABLE return_request_images MODIFY image_path VARCHAR(512) NULL,
 ADD submitted_by BIGINT UNSIGNED, ADD submission_version INT UNSIGNED NOT NULL DEFAULT 1,
 ADD description TEXT, ADD original_filename VARCHAR(255), ADD content_type VARCHAR(100),
 ADD file_size BIGINT UNSIGNED, ADD content_sha256 CHAR(64),
 ADD CONSTRAINT fk32_submitter FOREIGN KEY(submitted_by) REFERENCES users(id),
 ADD CONSTRAINT ck32_evidence_content CHECK(submission_version>=1 AND
 (NULLIF(TRIM(image_path),'') IS NOT NULL OR (submission_version>=2 AND NULLIF(TRIM(description),'') IS NOT NULL)));
ALTER TABLE return_request_history MODIFY note TEXT, ADD event_type VARCHAR(32);
ALTER TABLE ai_verifications MODIFY model_name VARCHAR(100) NULL,
 ADD requested_by BIGINT UNSIGNED, ADD attempt_no INT UNSIGNED,
 ADD request_evidence_version INT UNSIGNED, ADD item_verification_version INT UNSIGNED,
 ADD input_snapshot JSON, ADD result_details JSON, ADD prompt_version VARCHAR(50),
 ADD error_code VARCHAR(100), ADD error_message TEXT, ADD started_at DATETIME(6),
 ADD updated_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
 ADD CONSTRAINT fk32_ai_actor FOREIGN KEY(requested_by) REFERENCES users(id),
 ADD UNIQUE KEY uq32_attempt(return_request_id,attempt_no);
ALTER TABLE reports ADD resolution_note TEXT, ADD updated_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6);
ALTER TABLE notifications MODIFY content VARCHAR(1000) NOT NULL, ADD item_id BIGINT UNSIGNED,
 ADD CONSTRAINT fk32_notification_item FOREIGN KEY(item_id) REFERENCES items(id),
 ADD nearby_item_id BIGINT UNSIGNED GENERATED ALWAYS AS (IF(notification_type='NEARBY_CATEGORY_MATCH',item_id,NULL)) VIRTUAL,
 ADD UNIQUE KEY uq32_nearby(user_id,nearby_item_id);
CREATE TABLE alert_subscriptions (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, user_id BIGINT UNSIGNED NOT NULL, category_id BIGINT UNSIGNED NOT NULL,
 latitude DECIMAL(10,7) NOT NULL, longitude DECIMAL(10,7) NOT NULL,
 radius_m INT NOT NULL DEFAULT 500, is_active TINYINT NOT NULL DEFAULT 1,
 created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 KEY ix32_geo(category_id,is_active,latitude,longitude),
 CONSTRAINT fk32_alert_user FOREIGN KEY(user_id) REFERENCES users(id),
 CONSTRAINT fk32_alert_category FOREIGN KEY(category_id) REFERENCES item_categories(id),
 CONSTRAINT ck32_alert CHECK(latitude BETWEEN -90 AND 90 AND longitude BETWEEN -180 AND 180 AND radius_m>0 AND is_active IN(0,1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

DELIMITER $$
CREATE TRIGGER s32_request_insert BEFORE INSERT ON return_requests FOR EACH ROW
BEGIN
 DECLARE found_ok, user_ok, stock_ok, prior BIGINT UNSIGNED DEFAULT NULL;
 DECLARE state_before VARCHAR(30);
 IF NEW.status <> 'SUBMITTED' OR CHAR_LENGTH(TRIM(NEW.ownership_description))=0 THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S32: submit a new claim with ownership details';
 END IF;
 SELECT id INTO found_ok FROM items WHERE id=NEW.found_item_id AND item_type='FOUND' AND status='STORED'
 AND user_id<>NEW.requester_id AND deleted_at IS NULL FOR UPDATE;
 SELECT id INTO user_ok FROM users WHERE id=NEW.requester_id AND account_status='ACTIVE' AND deleted_at IS NULL
 AND claim_suspended=0 AND (claim_timeout_until IS NULL OR claim_timeout_until<=UTC_TIMESTAMP(6)) FOR UPDATE;
 SELECT id INTO stock_ok FROM item_storage WHERE stored_item_id=NEW.found_item_id AND confirmed_by IS NOT NULL
 AND received_at IS NOT NULL FOR UPDATE;
 IF found_ok IS NULL OR user_ok IS NULL OR stock_ok IS NULL THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S32: verify confirmed storage and applicant eligibility';
 END IF;
 SELECT id,status INTO prior,state_before FROM return_requests WHERE found_item_id=NEW.found_item_id
 AND requester_id=NEW.requester_id ORDER BY id DESC LIMIT 1;
 IF NOT (prior <=> NEW.previous_request_id) OR (prior IS NOT NULL AND state_before NOT IN ('SUPERSEDED','REJECTED')) THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S32: invalid predecessor';
 END IF;
END$$
CREATE TRIGGER s32_request_update BEFORE UPDATE ON return_requests FOR EACH ROW
BEGIN
 DECLARE valid_item BIGINT UNSIGNED DEFAULT NULL;
 DECLARE available BIGINT UNSIGNED DEFAULT NULL;
 IF OLD.status IN ('REJECTED','SUPERSEDED','COMPLETED') OR NEW.id<>OLD.id
 OR NEW.found_item_id<>OLD.found_item_id OR NEW.requester_id<>OLD.requester_id
 OR NOT (NEW.previous_request_id <=> OLD.previous_request_id)
 OR (OLD.status='APPROVED' AND NEW.status NOT IN ('APPROVED','COMPLETED'))
 OR (NEW.status='COMPLETED' AND OLD.status<>'APPROVED') THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S32: immutable decision, identity or invalid completion';
 END IF;
 IF NEW.status='APPROVED' AND OLD.status<>'APPROVED' THEN
   SELECT id INTO valid_item FROM items WHERE id=OLD.found_item_id AND item_type='FOUND'
    AND status='STORED' AND deleted_at IS NULL FOR UPDATE;
   SELECT id INTO available FROM item_storage WHERE stored_item_id=OLD.found_item_id AND received_at IS NOT NULL AND confirmed_by IS NOT NULL FOR UPDATE;
   IF OLD.status<>'ADMIN_REVIEW' OR valid_item IS NULL OR available IS NULL OR NEW.reviewed_by IS NULL OR NEW.approved_at IS NULL
   OR NOT EXISTS(SELECT 1 FROM users WHERE id=NEW.reviewed_by AND role='ADMIN' AND account_status='ACTIVE' AND deleted_at IS NULL)
   THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S32: approval requires current storage and admin review'; END IF;
 END IF;
END$$
-- Caller controls the transaction. Roll back on any error.
CREATE PROCEDURE s32_approve(IN p_request BIGINT UNSIGNED, IN p_admin BIGINT UNSIGNED, IN p_note TEXT)
SQL SECURITY INVOKER
BEGIN
 DECLARE iid,locked_id,admin_id BIGINT UNSIGNED DEFAULT NULL;
 SELECT found_item_id INTO iid FROM return_requests WHERE id=p_request;
 SELECT id INTO locked_id FROM items WHERE id=iid AND item_type='FOUND' AND status='STORED'
 AND deleted_at IS NULL FOR UPDATE;
 SELECT id INTO admin_id FROM users WHERE id=p_admin AND role='ADMIN' AND account_status='ACTIVE'
 AND deleted_at IS NULL FOR UPDATE;
 IF locked_id IS NULL OR admin_id IS NULL THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S32: invalid item or reviewer';
 END IF;
 UPDATE return_requests SET status='APPROVED',reviewed_by=p_admin,review_note=p_note,
 reviewed_at=UTC_TIMESTAMP(),approved_at=UTC_TIMESTAMP()
 WHERE id=p_request AND found_item_id=iid AND status='ADMIN_REVIEW';
 IF ROW_COUNT()<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S32: stale approval'; END IF;
 INSERT INTO return_request_history(return_request_id,changed_by,actor_type,previous_status,new_status,note)
 VALUES(p_request,p_admin,'ADMIN','ADMIN_REVIEW','APPROVED',p_note);
END$$
CREATE TRIGGER s32_protect_ai BEFORE DELETE ON ai_verifications FOR EACH ROW
 SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S32: retain verification records'$$
CREATE TRIGGER s32_protect_evidence BEFORE DELETE ON return_request_images FOR EACH ROW
 SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S32: retain submitted evidence'$$
DELIMITER ;
CREATE ALGORITHM=TEMPTABLE SQL SECURITY DEFINER VIEW public_images AS
SELECT p.id AS image_id,p.item_id,p.mime_type AS content_type,p.sort_order,
 CONCAT('/api/items/',i.id,'/images/',p.id) AS image_url
 FROM item_images p JOIN items i ON i.id=p.item_id
 WHERE i.deleted_at IS NULL AND p.deleted_at IS NULL AND CAST(p.image_type AS BINARY)='PUBLIC' AND CAST(LEFT(p.image_path,CHAR_LENGTH(CONCAT('public/items/',i.id,'/'))) AS BINARY)=CAST(CONCAT('public/items/',i.id,'/') AS BINARY)
 AND REGEXP_LIKE(CONVERT(SUBSTRING(p.image_path,CHAR_LENGTH(CONCAT('public/items/',i.id,'/'))+1) USING utf8mb4),'^[a-f0-9]{32}[.](jpg|png|webp)$','c')
 AND RIGHT(p.image_path,1) IN ('g','p');

CREATE ALGORITHM=TEMPTABLE SQL SECURITY DEFINER VIEW public_file_lookup AS
SELECT p.id AS image_id,p.item_id,p.mime_type AS content_type,p.image_path AS storage_key
 FROM item_images p JOIN items i ON i.id=p.item_id
 WHERE i.deleted_at IS NULL AND p.deleted_at IS NULL AND CAST(p.image_type AS BINARY)='PUBLIC' AND CAST(LEFT(p.image_path,CHAR_LENGTH(CONCAT('public/items/',i.id,'/'))) AS BINARY)=CAST(CONCAT('public/items/',i.id,'/') AS BINARY)
 AND REGEXP_LIKE(CONVERT(SUBSTRING(p.image_path,CHAR_LENGTH(CONCAT('public/items/',i.id,'/'))+1) USING utf8mb4),'^[a-f0-9]{32}[.](jpg|png|webp)$','c')
 AND RIGHT(p.image_path,1) IN ('g','p');

CREATE ALGORITHM=TEMPTABLE SQL SECURITY DEFINER VIEW private_item_images AS
SELECT i.user_id AS member_id,p.item_id,p.id AS image_id,p.mime_type AS content_type,p.image_path AS storage_key
 FROM item_images p JOIN items i ON i.id=p.item_id
 WHERE i.deleted_at IS NULL AND p.deleted_at IS NULL AND CAST(p.image_type AS BINARY)='PRIVATE' AND CAST(LEFT(p.image_path,CHAR_LENGTH(CONCAT('private/members/',i.user_id,'/items/',i.id,'/'))) AS BINARY)=CAST(CONCAT('private/members/',i.user_id,'/items/',i.id,'/') AS BINARY)
 AND REGEXP_LIKE(CONVERT(SUBSTRING(p.image_path,CHAR_LENGTH(CONCAT('private/members/',i.user_id,'/items/',i.id,'/'))+1) USING utf8mb4),'^[a-f0-9]{32}[.](jpg|png|webp)$','c')
 AND RIGHT(p.image_path,1) IN ('g','p');

CREATE ALGORITHM=TEMPTABLE SQL SECURITY DEFINER VIEW private_evidence AS
SELECT r.requester_id AS member_id,r.id AS request_id,e.id AS evidence_id,e.content_type,e.image_path AS storage_key
 FROM return_request_images e JOIN return_requests r ON r.id=e.return_request_id
 WHERE e.submitted_by=r.requester_id AND e.image_path IS NOT NULL AND CAST(LEFT(e.image_path,CHAR_LENGTH(CONCAT('private/members/',r.requester_id,'/evidence/',r.id,'/'))) AS BINARY)=CAST(CONCAT('private/members/',r.requester_id,'/evidence/',r.id,'/') AS BINARY)
 AND REGEXP_LIKE(CONVERT(SUBSTRING(e.image_path,CHAR_LENGTH(CONCAT('private/members/',r.requester_id,'/evidence/',r.id,'/'))+1) USING utf8mb4),'^[a-f0-9]{32}[.](jpg|png|webp)$','c')
 AND RIGHT(e.image_path,1) IN ('g','p');
