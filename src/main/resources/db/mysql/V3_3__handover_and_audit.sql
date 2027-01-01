-- MySQL 8.4. Stop writes and run database/v33/01_preflight.sql first.
DELIMITER $$
CREATE PROCEDURE s33_preflight()
SQL SECURITY INVOKER
BEGIN
 IF EXISTS(SELECT 1 FROM return_requests r JOIN items i ON i.id=r.found_item_id
 LEFT JOIN item_storage s ON s.stored_item_id=i.id
 WHERE r.status='APPROVED' AND (i.status NOT IN ('STORED','RETURN_IN_PROGRESS')
 OR i.deleted_at IS NOT NULL OR i.item_type<>'FOUND' OR s.received_at IS NULL OR s.confirmed_by IS NULL))
 OR EXISTS(SELECT 1 FROM return_requests r JOIN items i ON i.id=r.found_item_id
 WHERE r.status='COMPLETED' AND (i.status<>'RETURNED' OR r.completed_at IS NULL
 OR EXISTS(SELECT 1 FROM item_storage s WHERE s.stored_item_id=i.id)))
 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S33: reconcile legacy handovers before upgrade'; END IF;
END$$
DELIMITER ;
CALL s33_preflight();
DROP PROCEDURE s33_preflight;
UPDATE items i JOIN return_requests r ON r.approved_item_id=i.id
 SET i.status='RETURN_IN_PROGRESS' WHERE r.status='APPROVED' AND i.status='STORED';

CREATE TABLE claim_release_history (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
 user_id BIGINT UNSIGNED NOT NULL,
 admin_id BIGINT UNSIGNED NOT NULL,
 previous_count INT NOT NULL,
 previous_timeout DATETIME(6) NULL,
 previous_suspended TINYINT NOT NULL,
 reason VARCHAR(500) NOT NULL,
 released_at DATETIME(6) NOT NULL COMMENT 'UTC',
 KEY ix33_release(user_id,released_at DESC),
 CONSTRAINT fk33_member FOREIGN KEY(user_id) REFERENCES users(id),
 CONSTRAINT fk33_admin FOREIGN KEY(admin_id) REFERENCES users(id),
 CONSTRAINT ck33_release CHECK(user_id<>admin_id AND previous_count>=0 AND previous_suspended IN (0,1)
 AND CHAR_LENGTH(TRIM(reason))>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

DELIMITER $$
CREATE TRIGGER s33_release_update BEFORE UPDATE ON claim_release_history FOR EACH ROW
 SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S33: retain release history'$$
CREATE TRIGGER s33_release_delete BEFORE DELETE ON claim_release_history FOR EACH ROW
 SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S33: retain release history'$$

CREATE TRIGGER s33_ai_guard BEFORE UPDATE ON ai_verifications FOR EACH ROW
BEGIN
 IF OLD.analysis_status<>'PROCESSING' OR NEW.analysis_status NOT IN ('PROCESSING','COMPLETED','FAILED')
 OR OLD.id<>NEW.id OR OLD.return_request_id<>NEW.return_request_id OR NOT (OLD.attempt_no <=> NEW.attempt_no)
 OR NOT (OLD.input_snapshot <=> NEW.input_snapshot) THEN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S33: immutable AI attempt; insert a retry';
 END IF;
END$$

CREATE TRIGGER s33_transition BEFORE UPDATE ON return_requests FOR EACH ROW FOLLOWS s32_request_update
BEGIN
 DECLARE delivered BIGINT UNSIGNED DEFAULT NULL;
 IF NEW.status<>OLD.status AND NOT (
   (OLD.status='SUBMITTED' AND NEW.status IN ('AI_PROCESSING','ADMIN_REVIEW','SUPERSEDED')) OR
   (OLD.status='AI_PROCESSING' AND NEW.status IN ('ADMIN_REVIEW','SUPERSEDED')) OR
   (OLD.status='ADMIN_REVIEW' AND NEW.status IN ('ADDITIONAL_INFO','APPROVED','REJECTED','SUPERSEDED')) OR
   (OLD.status='ADDITIONAL_INFO' AND NEW.status IN ('AI_PROCESSING','ADMIN_REVIEW','SUPERSEDED')) OR
   (OLD.status='APPROVED' AND NEW.status='COMPLETED')) THEN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S33: invalid request transition';
 END IF;
 IF OLD.status='APPROVED' THEN
  IF NEW.status<>'COMPLETED' OR NEW.completed_at IS NULL OR NOT (OLD.reviewed_by <=> NEW.reviewed_by)
   OR NOT (OLD.reviewed_at <=> NEW.reviewed_at) OR NOT (BINARY OLD.review_note <=> BINARY NEW.review_note)
   OR NOT (OLD.approved_at <=> NEW.approved_at) OR NOT (OLD.lost_item_id <=> NEW.lost_item_id)
   OR NOT (BINARY OLD.ownership_description <=> BINARY NEW.ownership_description) THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S33: preserve approval';
  END IF;
  SELECT i.id INTO delivered FROM items i JOIN item_storage s ON s.item_id=i.id
   WHERE i.id=OLD.found_item_id AND i.status='RETURNED' AND s.storage_status='RETURNED'
   AND s.released_at=NEW.completed_at AND s.released_by IS NOT NULL LIMIT 1 FOR UPDATE;
  IF delivered IS NULL THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S33: handover required'; END IF;
 END IF;
END$$

CREATE TRIGGER s33_reserve AFTER UPDATE ON return_requests FOR EACH ROW
BEGIN
 IF NEW.status='APPROVED' AND OLD.status<>'APPROVED' THEN
  UPDATE items SET status='RETURN_IN_PROGRESS' WHERE id=NEW.found_item_id AND status='STORED';
  IF ROW_COUNT()<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S33: item already reserved'; END IF;
 END IF;
END$$
CREATE TRIGGER s33_item_guard BEFORE UPDATE ON items FOR EACH ROW
BEGIN
 IF OLD.item_type='FOUND' AND OLD.status IN ('RETURN_IN_PROGRESS','RETURNED') AND
 (NEW.item_type<>OLD.item_type OR (NEW.status<>OLD.status AND
 NOT (OLD.status='RETURN_IN_PROGRESS' AND NEW.status='RETURNED'))) THEN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S33: cannot reopen a reserved or returned item';
 END IF;
END$$

-- Top-level CALL only. SET TRANSACTION rejects nested transactions before any commit.
CREATE PROCEDURE s33_release(IN member_key BIGINT UNSIGNED, IN actor BIGINT UNSIGNED, IN why VARCHAR(500))
SQL SECURITY INVOKER
BEGIN
 SET TRANSACTION ISOLATION LEVEL READ COMMITTED;
 BEGIN
  DECLARE reviewer BIGINT UNSIGNED DEFAULT NULL;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;
  START TRANSACTION;
  SELECT id INTO reviewer FROM users WHERE id=actor AND role='ADMIN' AND account_status='ACTIVE'
   AND deleted_at IS NULL FOR UPDATE;
  IF reviewer IS NULL OR member_key=actor OR NULLIF(TRIM(why),'') IS NULL THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S33: release requires another admin and a reason';
  END IF;
  INSERT INTO claim_release_history(user_id,admin_id,previous_count,previous_timeout,previous_suspended,reason,released_at)
   SELECT id,reviewer,claim_fail_count,claim_timeout_until,claim_suspended,TRIM(why),UTC_TIMESTAMP(6)
   FROM users WHERE id=member_key AND deleted_at IS NULL AND
   (claim_suspended=1 OR claim_timeout_until>UTC_TIMESTAMP(6)) FOR UPDATE;
  IF ROW_COUNT()<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S33: no active restriction'; END IF;
  UPDATE users SET claim_suspended=0,claim_timeout_until=NULL,claim_fail_count=0 WHERE id=member_key;
  COMMIT;
 END;
END$$

-- Only a trusted backend supplies the authenticated subject. Never accept it from request data.
CREATE PROCEDURE s33_private_key(IN subject_id BIGINT UNSIGNED, IN kind VARCHAR(12),
 IN file_id BIGINT UNSIGNED, OUT file_key VARCHAR(512))
SQL SECURITY DEFINER
READS SQL DATA
BEGIN
 SET file_key=NULL;
 IF kind='ITEM' THEN
  SELECT MAX(v.storage_key) INTO file_key FROM private_item_images v JOIN users u ON u.id=v.member_id
   WHERE u.id=subject_id AND u.account_status='ACTIVE' AND u.deleted_at IS NULL AND v.image_id=file_id;
 ELSEIF kind='EVIDENCE' THEN
  SELECT MAX(v.storage_key) INTO file_key FROM private_evidence v JOIN users u ON u.id=v.member_id
   WHERE u.id=subject_id AND u.account_status='ACTIVE' AND u.deleted_at IS NULL AND v.evidence_id=file_id;
 END IF;
END$$

CREATE PROCEDURE s33_complete(IN req BIGINT UNSIGNED, IN actor BIGINT UNSIGNED, IN recipient BIGINT UNSIGNED)
SQL SECURITY INVOKER
BEGIN
 SET TRANSACTION ISOLATION LEVEL READ COMMITTED;
 BEGIN
  DECLARE iid,locked_item,reviewer,claimant,lost_key BIGINT UNSIGNED DEFAULT NULL;
  DECLARE stamp DATETIME;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;
  START TRANSACTION;
  SELECT found_item_id INTO iid FROM return_requests WHERE id=req;
  SELECT id INTO locked_item FROM items WHERE id=iid AND item_type='FOUND' AND status='RETURN_IN_PROGRESS'
   AND deleted_at IS NULL FOR UPDATE;
  SELECT id INTO reviewer FROM users WHERE id=actor AND role='ADMIN' AND account_status='ACTIVE'
   AND deleted_at IS NULL FOR UPDATE;
  SELECT requester_id,lost_item_id INTO claimant,lost_key FROM return_requests
   WHERE id=req AND found_item_id=iid AND status='APPROVED' FOR UPDATE;
  IF locked_item IS NULL OR reviewer IS NULL OR claimant IS NULL OR NOT (claimant <=> recipient) THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S33: check approval, recipient and staff identity';
  END IF;
  SET stamp=UTC_TIMESTAMP();
  UPDATE item_storage SET storage_status='RETURNED',released_at=stamp,released_by=reviewer
   WHERE stored_item_id=iid AND received_at IS NOT NULL AND confirmed_by IS NOT NULL;
  IF ROW_COUNT()<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S33: missing confirmed stock'; END IF;
  UPDATE items SET status='RETURNED' WHERE id=iid;
  IF lost_key IS NOT NULL THEN
   UPDATE items SET status='RESOLVED' WHERE id=lost_key AND user_id=claimant AND item_type='LOST'
    AND status IN ('SEARCHING','RETURN_IN_PROGRESS') AND deleted_at IS NULL;
   IF ROW_COUNT()<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='S33: check linked lost item'; END IF;
  END IF;
  UPDATE return_requests SET status='COMPLETED',completed_at=stamp WHERE id=req;
  INSERT INTO return_request_history(return_request_id,changed_by,actor_type,previous_status,new_status,event_type)
   VALUES(req,reviewer,'ADMIN','APPROVED','COMPLETED','HANDOVER');
  -- Lock competitors before recording their exact previous state.
  UPDATE return_requests SET status=status WHERE found_item_id=iid AND active_slot=1;
  INSERT INTO return_request_history(return_request_id,changed_by,actor_type,previous_status,new_status,event_type)
   SELECT id,reviewer,'ADMIN',status,'SUPERSEDED','OTHER_CLAIM_COMPLETED' FROM return_requests
   WHERE found_item_id=iid AND active_slot=1;
  INSERT INTO notifications(user_id,item_id,return_request_id,notification_type,title,content)
   SELECT requester_id,iid,id,'REQUEST_SUPERSEDED','신청 종료','물품 반환이 완료되어 신청이 종료되었습니다.'
   FROM return_requests WHERE found_item_id=iid AND active_slot=1;
  UPDATE return_requests SET status='SUPERSEDED' WHERE found_item_id=iid AND active_slot=1;
  INSERT INTO notifications(user_id,item_id,return_request_id,notification_type,title,content)
   VALUES(claimant,iid,req,'RETURN_COMPLETED','반환 완료','물품 인계가 완료되었습니다.');
  COMMIT;
 END;
END$$
DELIMITER ;
