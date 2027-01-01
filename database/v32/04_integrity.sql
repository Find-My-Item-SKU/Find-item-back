-- Isolated database only. New connection, stop on error. Fixture changes always roll back.
DELIMITER $$
CREATE PROCEDURE test_s32()
SQL SECURITY INVOKER
BEGIN
 DECLARE owner_id,uid,aid,iid,rid,other_id,second_id,third_id,slot_id,category_key,place_key BIGINT UNSIGNED;
 DECLARE blocked INT DEFAULT 0;
 DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;
 START TRANSACTION;
 INSERT INTO item_categories(name) VALUES(UUID());
 SET category_key=LAST_INSERT_ID();
 INSERT INTO storage_locations(name,address) VALUES('s32','test');
 SET place_key=LAST_INSERT_ID();
 INSERT INTO users(email,password_hash,nickname) VALUES(CONCAT(UUID(),'@example.invalid'),'demo','finder');
 SET owner_id=LAST_INSERT_ID();
 INSERT INTO users(email,password_hash,nickname) VALUES(CONCAT(UUID(),'@example.invalid'),'demo','applicant');
 SET uid=LAST_INSERT_ID();
 INSERT INTO users(email,password_hash,nickname,role) VALUES(CONCAT(UUID(),'@example.invalid'),'demo','admin','ADMIN');
 SET aid=LAST_INSERT_ID();
 INSERT INTO users(email,password_hash,nickname) VALUES(CONCAT(UUID(),'@example.invalid'),'demo','other');
 SET other_id=LAST_INSERT_ID();
 INSERT INTO items(user_id,category_id,item_type,title,status) VALUES(owner_id,category_key,'FOUND','demo','STORED');
 SET iid=LAST_INSERT_ID();
 INSERT INTO item_images(item_id,image_type,image_path) VALUES(iid,'PUBLIC',CONCAT('public/items/',iid,'/',REPEAT('a',32),'.jpg')),
 (iid,'PUBLIC',CONCAT('private/members/',owner_id,'/items/',iid,'/',REPEAT('b',32),'.jpg')),
 (iid,'PRIVATE',CONCAT('private/members/',owner_id,'/items/',iid,'/',REPEAT('c',32),'.jpg'));
 IF (SELECT COUNT(*) FROM public_images WHERE item_id=iid)<>1 OR (SELECT COUNT(*) FROM private_item_images WHERE item_id=iid)<>1
 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='photo separation failed'; END IF;
 INSERT INTO alert_subscriptions(user_id,category_id,latitude,longitude) VALUES(uid,category_key,37,127);
 IF NOT EXISTS(SELECT 1 FROM alert_subscriptions WHERE user_id=uid AND radius_m=500 AND is_active=1) THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='subscription failed'; END IF;
 BEGIN
  DECLARE CONTINUE HANDLER FOR SQLSTATE '45000' SET blocked=blocked+1;
  INSERT INTO return_requests(found_item_id,requester_id,ownership_description,status) VALUES(iid,uid,'no stock','SUBMITTED');
 END;
 INSERT INTO item_storage(item_id,storage_location_id,storage_status,confirmed_by,received_at) VALUES(iid,place_key,'STORED',aid,NOW());
 SET slot_id=LAST_INSERT_ID();
 UPDATE users SET claim_suspended=1 WHERE id=uid;
 BEGIN
  DECLARE CONTINUE HANDLER FOR SQLSTATE '45000' SET blocked=blocked+1;
  INSERT INTO return_requests(found_item_id,requester_id,ownership_description,status) VALUES(iid,uid,'suspended','SUBMITTED');
  UPDATE users SET claim_suspended=0,claim_timeout_until=UTC_TIMESTAMP(6)+INTERVAL 1 HOUR WHERE id=uid;
  INSERT INTO return_requests(found_item_id,requester_id,ownership_description,status) VALUES(iid,uid,'timeout','SUBMITTED');
 END;
 UPDATE users SET claim_timeout_until=NULL WHERE id=uid;
 INSERT INTO return_requests(found_item_id,requester_id,ownership_description,status) VALUES(iid,uid,'original','SUBMITTED');
 SET rid=LAST_INSERT_ID();
 UPDATE return_requests SET status='ADMIN_REVIEW' WHERE id=rid;
 CALL s08_reject(rid,aid,'insufficient','INSUFFICIENT_EVIDENCE',0);
 UPDATE item_storage SET storage_status='RETURNED',released_at=NOW() WHERE id=slot_id;
 BEGIN
  DECLARE CONTINUE HANDLER FOR SQLSTATE '45000' SET blocked=blocked+1;
  CALL s08_reapply(iid,uid,rid,'missing stock',@out32);
 END;
 UPDATE item_storage SET storage_status='STORED',released_at=NULL WHERE id=slot_id;
 BEGIN
  DECLARE CONTINUE HANDLER FOR SQLSTATE '45000' SET blocked=blocked+1;
  UPDATE return_requests SET review_note='rewrite', reviewed_by=NULL WHERE id=rid;
  INSERT INTO return_requests(found_item_id,requester_id,ownership_description,status,previous_request_id) VALUES(iid,other_id,'different user','SUBMITTED',rid);
  INSERT INTO return_requests(found_item_id,requester_id,ownership_description,status) VALUES(iid,uid,'missing link','SUBMITTED');
 END;
 IF blocked<>7 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='missing guard'; END IF;
 CALL s08_reapply(iid,uid,rid,'retry',second_id);
 INSERT INTO return_requests(found_item_id,requester_id,ownership_description,status) VALUES(iid,other_id,'another','SUBMITTED');
 SET third_id=LAST_INSERT_ID();
 UPDATE return_requests SET status='ADMIN_REVIEW' WHERE id IN (second_id,third_id);
 CALL s32_approve(second_id,aid,'confirmed');
 IF NOT EXISTS(SELECT 1 FROM return_request_history WHERE return_request_id=second_id AND new_status='APPROVED' AND changed_by=aid)
 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='missing approval history'; END IF;
 BEGIN
  DECLARE CONTINUE HANDLER FOR 1062 SET blocked=blocked+1;
  UPDATE return_requests SET status='APPROVED',reviewed_by=aid,approved_at=NOW() WHERE id=third_id;
  UPDATE return_requests SET status='COMPLETED',completed_at=NOW() WHERE id=second_id;
  UPDATE return_requests SET status='APPROVED',reviewed_by=aid,approved_at=NOW() WHERE id=third_id;
 END;
 IF blocked<>9 OR (SELECT COUNT(*) FROM return_requests WHERE approved_item_id=iid)<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='duplicate approval'; END IF;
 ROLLBACK;
 SELECT blocked AS expected_9, IF(EXISTS(SELECT 1 FROM users WHERE id=uid),'FAIL','PASS') AS rollback_result;
END$$
DELIMITER ;
CALL test_s32();
DROP PROCEDURE test_s32;
