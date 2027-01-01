-- Run only on an isolated, seeded MySQL 8.4 database after Flyway V3.3.
-- Use a new session and stop on errors. No COMMIT in the procedures.
DELIMITER $$
CREATE PROCEDURE test_s08_v33()
SQL SECURITY INVOKER
BEGIN
 DECLARE uid,owner_id,aid,iid,rid,first_id,old_id BIGINT UNSIGNED;
 DECLARE blocked,n INT DEFAULT 0;
 DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;
 START TRANSACTION;
 INSERT INTO users(email,password_hash,nickname) VALUES(CONCAT(UUID(),'@example.invalid'),'demo','finder');
 SET owner_id=LAST_INSERT_ID();
 INSERT INTO users(email,password_hash,nickname) VALUES(CONCAT(UUID(),'@example.invalid'),'demo','applicant');
 SET uid=LAST_INSERT_ID();
 INSERT INTO users(email,password_hash,nickname,role) VALUES(CONCAT(UUID(),'@example.invalid'),'demo','review','ADMIN');
 SET aid=LAST_INSERT_ID();
 INSERT INTO items(user_id,category_id,item_type,title,description,occurred_at,place_description,status)
 VALUES(owner_id,1,'FOUND','demo','black',NOW(),'hall','STORED');
 SET iid=LAST_INSERT_ID();
 INSERT INTO item_storage(item_id,storage_location_id,storage_status,confirmed_by,received_at)
 VALUES(iid,1,'STORED',aid,NOW());
 INSERT INTO return_requests(found_item_id,requester_id,ownership_description,status) VALUES(iid,uid,'original','SUBMITTED');
 SET first_id=LAST_INSERT_ID();
 UPDATE return_requests SET status='ADMIN_REVIEW' WHERE id=first_id;
 INSERT INTO return_request_images(return_request_id,image_path) VALUES(first_id,'demo.jpg');
 INSERT INTO ai_verifications(return_request_id,analysis_status,model_name) VALUES(first_id,'COMPLETED','demo');
 CALL s08_reject(first_id,aid,'missing details','INSUFFICIENT_EVIDENCE',0);
 CALL s08_reapply(iid,uid,first_id,'second',old_id);
 CALL s08_reapply(iid,uid,old_id,'third',rid);
 IF (SELECT claim_fail_count FROM users WHERE id=uid)<>0 OR NOT EXISTS(
 SELECT 1 FROM return_requests r JOIN return_request_history h ON h.return_request_id=r.id
 JOIN ai_verifications a ON a.return_request_id=r.id JOIN return_request_images i ON i.return_request_id=r.id
 WHERE r.id=first_id AND r.status='REJECTED' AND h.note='missing details' AND h.counts_toward_limit=0)
 OR NOT EXISTS(SELECT 1 FROM return_requests WHERE id=old_id AND previous_request_id=first_id AND status='SUPERSEDED')
 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='History or counter failed'; END IF;
 BEGIN
   DECLARE CONTINUE HANDLER FOR SQLSTATE '45000' SET blocked=blocked+1;
   DELETE FROM return_requests WHERE id=first_id;
   DELETE FROM return_request_history WHERE return_request_id=first_id;
   CALL s08_reapply(iid,uid,first_id,'stale',@ignored);
   CALL s08_reject(first_id,aid,'duplicate','FALSE_CLAIM',1);
 END;
 IF blocked<>4 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Expected four blocked actions'; END IF;
 WHILE n<6 DO
   SET n=n+1;
   UPDATE return_requests SET status='ADMIN_REVIEW' WHERE id=rid;
   CALL s08_reject(rid,aid,'admin confirmed','FALSE_CLAIM',1);
   IF n IN (3,6) THEN
     BEGIN
       DECLARE CONTINUE HANDLER FOR SQLSTATE '45000' SET blocked=blocked+1;
       CALL s08_reapply(iid,uid,rid,'blocked',@ignored);
     END;
     IF n=3 THEN
       IF NOT EXISTS(SELECT 1 FROM users WHERE id=uid AND TIMESTAMPDIFF(SECOND,UTC_TIMESTAMP(6),claim_timeout_until) BETWEEN 590 AND 600)
       THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Timeout failed'; END IF;
       UPDATE users SET claim_timeout_until=UTC_TIMESTAMP(6) WHERE id=uid;
     END IF;
   END IF;
   IF n<6 THEN SET old_id=rid; CALL s08_reapply(iid,uid,old_id,'retry',rid); END IF;
 END WHILE;
 IF blocked<>6 OR NOT EXISTS(SELECT 1 FROM users WHERE id=uid AND claim_suspended=1 AND claim_fail_count=6)
 OR (SELECT COUNT(*) FROM return_request_history h JOIN return_requests r ON h.return_request_id=r.id WHERE r.requester_id=uid AND h.new_status='REJECTED')<>7
 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Audit or restriction failed'; END IF;
 ROLLBACK;
 SELECT IF(EXISTS(SELECT 1 FROM users WHERE id=uid),'FAIL','PASS') AS s08_rollback;
END$$
DELIMITER ;
CALL test_s08_v33();
DROP PROCEDURE test_s08_v33;
