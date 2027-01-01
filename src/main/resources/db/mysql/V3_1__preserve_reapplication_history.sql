-- v3.1 / MySQL 8.4. Replaces the D06 delete-and-recreate policy.
-- Existing decisions remain unclassified. Do not reconstruct penalties from them.
ALTER TABLE users
 ADD COLUMN claim_fail_count INT NOT NULL DEFAULT 0,
 ADD COLUMN claim_timeout_until DATETIME(6) NULL COMMENT 'UTC',
 ADD COLUMN claim_suspended TINYINT NOT NULL DEFAULT 0,
 ADD CONSTRAINT ck_s08_count CHECK (claim_fail_count>=0),
 ADD CONSTRAINT ck_s08_suspended CHECK (claim_suspended IN (0,1));

ALTER TABLE return_requests
 ADD COLUMN previous_request_id BIGINT UNSIGNED NULL,
 ADD COLUMN active_slot TINYINT GENERATED ALWAYS AS
 (CASE WHEN status IN ('SUBMITTED','AI_PROCESSING','ADMIN_REVIEW','ADDITIONAL_INFO','APPROVED') THEN 1 ELSE NULL END) VIRTUAL,
 ADD CONSTRAINT ck_s08_status CHECK(status IN ('SUBMITTED','AI_PROCESSING','ADMIN_REVIEW','ADDITIONAL_INFO','APPROVED','REJECTED','COMPLETED','SUPERSEDED')),
 ADD UNIQUE KEY uq_s08_active(found_item_id,requester_id,active_slot),
 ADD UNIQUE KEY uq_s08_successor(previous_request_id),
 ADD CONSTRAINT fk_s08_previous FOREIGN KEY(previous_request_id) REFERENCES return_requests(id) ON DELETE RESTRICT;
ALTER TABLE return_requests DROP INDEX uk_return_requests_found_requester;

ALTER TABLE return_request_images DROP FOREIGN KEY fk_return_request_images_req,
 ADD CONSTRAINT fk_s08_image FOREIGN KEY(return_request_id) REFERENCES return_requests(id) ON DELETE RESTRICT;
ALTER TABLE ai_verifications DROP FOREIGN KEY fk_ai_verifications_req,
 ADD CONSTRAINT fk_s08_ai FOREIGN KEY(return_request_id) REFERENCES return_requests(id) ON DELETE RESTRICT;
ALTER TABLE return_request_history DROP FOREIGN KEY fk_return_request_history_req,
 ADD CONSTRAINT fk_s08_history FOREIGN KEY(return_request_id) REFERENCES return_requests(id) ON DELETE RESTRICT;

ALTER TABLE return_request_history
 ADD COLUMN rejection_type VARCHAR(30) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '거절 유형. 과거 미분류 및 일반 사건은 NULL',
 ADD COLUMN counts_toward_limit TINYINT NULL COMMENT '제재 포함 1, 제외 0. 일반 사건 및 기존 미분류는 NULL',
 ADD CONSTRAINT ck_s08_decision CHECK (
   (rejection_type IS NULL AND counts_toward_limit IS NULL)
   OR (new_status='REJECTED' AND actor_type='ADMIN' AND changed_by IS NOT NULL
     AND note IS NOT NULL AND CHAR_LENGTH(TRIM(note))>0
     AND rejection_type IS NOT NULL AND counts_toward_limit IS NOT NULL
     AND ((rejection_type='INSUFFICIENT_EVIDENCE' AND counts_toward_limit=0)
       OR (rejection_type='INFORMATION_MISMATCH' AND counts_toward_limit IN (0,1))
       OR (rejection_type IN ('FALSE_CLAIM','REPEATED_ABUSE') AND counts_toward_limit=1)))
 );
DELIMITER $$
CREATE TRIGGER s08_classify BEFORE INSERT ON return_request_history FOR EACH ROW
BEGIN
 IF NEW.new_status='REJECTED' AND (NEW.rejection_type IS NULL OR NEW.counts_toward_limit IS NULL OR NEW.previous_status IS NULL OR NEW.previous_status<>'ADMIN_REVIEW') THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S08: classify every new admin rejection';
 END IF;

END$$
CREATE TRIGGER s08_immutable_update BEFORE UPDATE ON return_request_history FOR EACH ROW
 SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S08: append-only history'$$
CREATE TRIGGER s08_immutable_delete BEFORE DELETE ON return_request_history FOR EACH ROW
 SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S08: append-only history'$$
CREATE TRIGGER s08_keep_request BEFORE DELETE ON return_requests FOR EACH ROW
 SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S08: preserve request, use SUPERSEDED'$$
CREATE TRIGGER s08_keep_decision BEFORE UPDATE ON return_requests FOR EACH ROW
BEGIN
 IF OLD.status IN ('REJECTED','SUPERSEDED') AND
 (NEW.status<>OLD.status OR NOT (BINARY NEW.ownership_description <=> BINARY OLD.ownership_description)
 OR NEW.found_item_id<>OLD.found_item_id OR NEW.requester_id<>OLD.requester_id
 OR NOT (NEW.previous_request_id <=> OLD.previous_request_id)) THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S08: closed request must be preserved';
 END IF;
END$$
DELIMITER ;

-- Caller owns transaction, authentication and permissions. Never use autocommit.
DELIMITER $$
CREATE PROCEDURE s08_reapply(IN p_item BIGINT UNSIGNED, IN p_user BIGINT UNSIGNED,
 IN p_prior BIGINT UNSIGNED, IN p_description TEXT, OUT p_new BIGINT UNSIGNED)
SQL SECURITY INVOKER
BEGIN
 DECLARE ok_item,ok_user,prior_id BIGINT UNSIGNED DEFAULT NULL;
 DECLARE prior_state VARCHAR(30);
 SET p_new=NULL;
 SELECT id INTO ok_item FROM items WHERE id=p_item AND item_type='FOUND' AND status='STORED'
 AND deleted_at IS NULL AND user_id<>p_user FOR UPDATE;
 SELECT id INTO ok_user FROM users WHERE id=p_user AND account_status='ACTIVE' AND deleted_at IS NULL
 AND claim_suspended=0 AND (claim_timeout_until IS NULL OR claim_timeout_until<=UTC_TIMESTAMP(6)) FOR UPDATE;
 SELECT id,status INTO prior_id,prior_state FROM return_requests
 WHERE found_item_id=p_item AND requester_id=p_user ORDER BY id DESC LIMIT 1 FOR UPDATE;
 IF ok_item IS NULL OR ok_user IS NULL OR p_prior IS NULL OR NOT (prior_id <=> p_prior)
    OR prior_state NOT IN ('REJECTED','SUBMITTED','AI_PROCESSING','ADMIN_REVIEW','ADDITIONAL_INFO')
    OR p_description IS NULL OR CHAR_LENGTH(TRIM(p_description))=0 THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S08: stale or ineligible reapplication';
 END IF;
 IF prior_state<>'REJECTED' THEN
   UPDATE return_requests SET status='SUPERSEDED' WHERE id=prior_id;
   INSERT INTO return_request_history(return_request_id,changed_by,actor_type,previous_status,new_status,note)
   VALUES(prior_id,p_user,'USER',prior_state,'SUPERSEDED','Replaced on reapplication');
 END IF;
 INSERT INTO return_requests(found_item_id,requester_id,ownership_description,status,previous_request_id)
 VALUES(p_item,p_user,p_description,'SUBMITTED',prior_id);
 SET p_new=LAST_INSERT_ID();
 INSERT INTO return_request_history(return_request_id,changed_by,actor_type,new_status)
 VALUES(p_new,p_user,'USER','SUBMITTED');
END$$

CREATE PROCEDURE s08_reject(IN p_request BIGINT UNSIGNED,IN p_admin BIGINT UNSIGNED,
 IN p_reason VARCHAR(500), IN p_kind VARCHAR(30), IN p_counted TINYINT)
SQL SECURITY INVOKER
BEGIN
 DECLARE iid,uid,locked_item,locked_user BIGINT UNSIGNED DEFAULT NULL;
 DECLARE decision_time DATETIME(6);
 SELECT found_item_id,requester_id INTO iid,uid FROM return_requests WHERE id=p_request;
 SELECT id INTO locked_item FROM items WHERE id=iid AND status='STORED' AND item_type='FOUND' AND deleted_at IS NULL FOR UPDATE;
 SELECT id INTO locked_user FROM users WHERE id=uid FOR UPDATE;
 IF locked_item IS NULL OR locked_user IS NULL OR p_reason IS NULL OR CHAR_LENGTH(TRIM(p_reason))=0
    OR p_counted IS NULL OR p_kind IS NULL OR NOT (
      (BINARY p_kind='INSUFFICIENT_EVIDENCE' AND p_counted=0)
      OR (BINARY p_kind='INFORMATION_MISMATCH' AND p_counted IN (0,1))
      OR (BINARY p_kind IN ('FALSE_CLAIM','REPEATED_ABUSE') AND p_counted=1))
    OR NOT EXISTS (SELECT 1 FROM users WHERE id=p_admin AND role='ADMIN' AND account_status='ACTIVE' AND deleted_at IS NULL) THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S08: invalid review';
 END IF;
 SET decision_time=UTC_TIMESTAMP(6);
 UPDATE return_requests SET status='REJECTED',reviewed_by=p_admin,review_note=p_reason,reviewed_at=decision_time
 WHERE id=p_request AND found_item_id=iid AND requester_id=uid AND status='ADMIN_REVIEW';
 IF ROW_COUNT()<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S08: already reviewed or not ready'; END IF;
 INSERT INTO return_request_history(return_request_id,changed_by,actor_type,previous_status,new_status,note,rejection_type,counts_toward_limit)
 VALUES(p_request,p_admin,'ADMIN','ADMIN_REVIEW','REJECTED',p_reason,p_kind,p_counted);
 IF p_counted=1 THEN
   UPDATE users SET claim_timeout_until=CASE WHEN claim_fail_count>=5 THEN NULL
     WHEN claim_fail_count=2 THEN DATE_ADD(decision_time,INTERVAL 10 MINUTE) ELSE claim_timeout_until END,
     claim_suspended=IF(claim_fail_count>=5,1,claim_suspended),claim_fail_count=claim_fail_count+1 WHERE id=uid;
 END IF;
 INSERT INTO notifications(user_id,return_request_id,notification_type,title,content)
 VALUES(uid,p_request,'REQUEST_REJECTED','반환 신청 결과','내 신청에서 결과를 확인해 주세요.');
END$$
DELIMITER ;
