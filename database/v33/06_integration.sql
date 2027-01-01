-- Run ONCE after 05, in a new connection. Commits the demo handover.
USE fmi_review_v33;
SELECT id INTO @staff FROM users WHERE email='staff33@example.invalid';
SELECT id INTO @member FROM users WHERE email='hold33@example.invalid';
SELECT id INTO @owner FROM users WHERE email='owner33@example.invalid';
SELECT id INTO @other FROM users WHERE email='other33@example.invalid';
SELECT id INTO @finder FROM users WHERE email='finder33@example.invalid';
SELECT id,found_item_id,lost_item_id INTO @req,@item,@lost FROM return_requests WHERE requester_id=@owner;
SELECT id INTO @second FROM return_requests WHERE requester_id=@other;
SELECT id INTO @ai FROM ai_verifications WHERE return_request_id=@req;
SELECT id INTO @evidence FROM return_request_images WHERE return_request_id=@req;
SELECT id INTO @photo FROM item_images WHERE item_id=@item AND image_type='PRIVATE';
DELIMITER $$
CREATE TRIGGER demo33_fail BEFORE INSERT ON notifications FOR EACH ROW
BEGIN
 IF NEW.notification_type='RETURN_COMPLETED' THEN
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='intentional late failure';
 END IF;
END$$
CREATE PROCEDURE demo33_before()
BEGIN
 DECLARE n INT DEFAULT 0;
 DECLARE msg TEXT;
 IF @req IS NULL OR @staff IS NULL OR @member IS NULL OR @second IS NULL
 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Load 05 first'; END IF;
 CALL s33_private_key(@other,'EVIDENCE',@evidence,@key33);
 IF @key33 IS NOT NULL THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Evidence exposed'; END IF;
 CALL s33_private_key(@owner,'EVIDENCE',@evidence,@key33);
 IF @key33 IS NULL THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Evidence missing'; END IF;
 CALL s33_private_key(@owner,'ITEM',@photo,@key33);
 IF @key33 IS NOT NULL THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Photo exposed'; END IF;
 CALL s33_private_key(@finder,'ITEM',@photo,@key33);
 IF @key33 IS NULL THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Photo missing'; END IF;
 BEGIN
  DECLARE CONTINUE HANDLER FOR SQLSTATE '45000' SET n=n+1;
  INSERT INTO return_requests(found_item_id,requester_id,ownership_description,status)
    VALUES(@item,@staff,'late applicant','SUBMITTED');
  UPDATE return_requests SET status='REJECTED' WHERE id=@second;
  UPDATE return_requests SET status='COMPLETED',completed_at=UTC_TIMESTAMP() WHERE id=@req;
  UPDATE items SET status='STORED' WHERE id=@item;
  UPDATE ai_verifications SET result='MISMATCH' WHERE id=@ai;
  DELETE FROM ai_verifications WHERE id=@ai;
  CALL s33_complete(@req,@other,@owner);
  CALL s33_complete(@req,@staff,@other);
  CALL s33_release(@member,@staff,'   ');
  CALL s33_release(@member,@other,'not admin');
 END;
 IF n<>10 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Missing pre-handover guard'; END IF;
 BEGIN
  DECLARE CONTINUE HANDLER FOR SQLSTATE '45000' BEGIN GET DIAGNOSTICS CONDITION 1 msg=MESSAGE_TEXT; END;
  CALL s33_complete(@req,@staff,@owner);
 END;
 IF NOT (msg <=> 'intentional late failure') OR NOT EXISTS(SELECT 1 FROM item_storage WHERE stored_item_id=@item)
 OR NOT EXISTS(SELECT 1 FROM items WHERE id=@item AND status='RETURN_IN_PROGRESS')
 OR NOT EXISTS(SELECT 1 FROM items WHERE id=@lost AND status='SEARCHING')
 OR NOT EXISTS(SELECT 1 FROM return_requests WHERE id=@req AND status='APPROVED')
 OR NOT EXISTS(SELECT 1 FROM return_requests WHERE id=@second AND status='SUBMITTED')
 OR EXISTS(SELECT 1 FROM notifications WHERE item_id=@item)
 OR EXISTS(SELECT 1 FROM return_request_history WHERE return_request_id IN (@req,@second) AND new_status IN ('COMPLETED','SUPERSEDED'))
 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Late error did not roll back'; END IF;
 SELECT n AS blocked_before,'PASS' AS rollback_and_photo;
END$$
DELIMITER ;
CALL demo33_before();
DROP TRIGGER demo33_fail;
DROP PROCEDURE demo33_before;
CALL s33_complete(@req,@staff,@owner);
CALL s33_release(@member,@staff,'오인 제재 확인 후 해제');
DELIMITER $$
CREATE PROCEDURE demo33_after()
BEGIN
 DECLARE n INT DEFAULT 0;
 BEGIN
  DECLARE CONTINUE HANDLER FOR SQLSTATE '45000' SET n=n+1;
  CALL s33_complete(@req,@staff,@owner);
  CALL s33_release(@member,@staff,'duplicate');
  UPDATE claim_release_history SET reason='rewrite' WHERE user_id=@member;
  DELETE FROM claim_release_history WHERE user_id=@member;
  UPDATE return_requests SET status='ADMIN_REVIEW' WHERE id=@req;
 END;
 IF n<>5 OR NOT EXISTS(SELECT 1 FROM items WHERE id=@item AND status='RETURNED')
 OR NOT EXISTS(SELECT 1 FROM items WHERE id=@lost AND status='RESOLVED')
 OR NOT EXISTS(SELECT 1 FROM item_storage WHERE item_id=@item AND storage_status='RETURNED' AND released_by=@staff AND released_at IS NOT NULL)
 OR NOT EXISTS(SELECT 1 FROM return_requests WHERE id=@req AND status='COMPLETED')
 OR NOT EXISTS(SELECT 1 FROM return_requests WHERE id=@second AND status='SUPERSEDED')
 OR (SELECT COUNT(*) FROM notifications WHERE item_id=@item AND notification_type IN ('RETURN_COMPLETED','REQUEST_SUPERSEDED'))<>2
 OR (SELECT COUNT(*) FROM return_request_history WHERE return_request_id IN (@req,@second) AND new_status IN ('COMPLETED','SUPERSEDED'))<>2
 OR NOT EXISTS(SELECT 1 FROM users WHERE id=@member AND claim_fail_count=0 AND claim_suspended=0 AND claim_timeout_until IS NULL)
 OR NOT EXISTS(SELECT 1 FROM claim_release_history WHERE user_id=@member AND admin_id=@staff AND previous_count=6 AND previous_suspended=1)
 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Incomplete handover or release'; END IF;
 SELECT n AS blocked_after,'PASS' AS handover_and_release;
END$$
DELIMITER ;
CALL demo33_after();
DROP PROCEDURE demo33_after;
