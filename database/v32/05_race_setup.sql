-- Disposable empty review schema only. Commits fixtures.
USE fmi_review_v32;
CREATE TABLE race_fixture (a BIGINT UNSIGNED,b BIGINT UNSIGNED,admin_id BIGINT UNSIGNED);
START TRANSACTION;
 INSERT INTO item_categories(name) VALUES(UUID());
 SET @category_key=LAST_INSERT_ID();
 INSERT INTO storage_locations(name,address) VALUES('s32','test');
 SET @place_key=LAST_INSERT_ID();
 INSERT INTO users(email,password_hash,nickname) VALUES(CONCAT(UUID(),'@example.invalid'),'demo','finder');
 SET @owner_id=LAST_INSERT_ID();
 INSERT INTO users(email,password_hash,nickname) VALUES(CONCAT(UUID(),'@example.invalid'),'demo','applicant');
 SET @uid=LAST_INSERT_ID();
 INSERT INTO users(email,password_hash,nickname,role) VALUES(CONCAT(UUID(),'@example.invalid'),'demo','admin','ADMIN');
 SET @aid=LAST_INSERT_ID();
 INSERT INTO users(email,password_hash,nickname) VALUES(CONCAT(UUID(),'@example.invalid'),'demo','other');
 SET @other_id=LAST_INSERT_ID();
 INSERT INTO items(user_id,category_id,item_type,title,status) VALUES(@owner_id,@category_key,'FOUND','demo','STORED');
 SET @iid=LAST_INSERT_ID();

INSERT INTO item_storage(item_id,storage_location_id,storage_status,confirmed_by,received_at) VALUES(@iid,@place_key,'STORED',@aid,NOW());
INSERT INTO return_requests(found_item_id,requester_id,ownership_description,status) VALUES(@iid,@uid,'a','SUBMITTED');
SET @a=LAST_INSERT_ID();
INSERT INTO return_requests(found_item_id,requester_id,ownership_description,status) VALUES(@iid,@other_id,'b','SUBMITTED');
SET @b=LAST_INSERT_ID();
UPDATE return_requests SET status='ADMIN_REVIEW' WHERE id IN (@a,@b);
INSERT INTO race_fixture VALUES(@a,@b,@aid);
COMMIT;
