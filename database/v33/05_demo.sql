-- Disposable review DB only. Run once. No login credentials or actual photos.
USE fmi_review_v33;
SET NAMES utf8mb4;
START TRANSACTION;
INSERT INTO users(email,password_hash,nickname,role) VALUES
 ('staff33@example.invalid','!disabled','행정실 담당자','ADMIN'),
 ('finder33@example.invalid','!disabled','습득자 하늘','USER'),
 ('owner33@example.invalid','!disabled','신청자 다온','USER'),
 ('other33@example.invalid','!disabled','신청자 보람','USER'),
 ('hold33@example.invalid','!disabled','제한 회원 솔','USER');
SELECT id INTO @staff FROM users WHERE email='staff33@example.invalid';
SELECT id INTO @finder FROM users WHERE email='finder33@example.invalid';
SELECT id INTO @owner FROM users WHERE email='owner33@example.invalid';
SELECT id INTO @other FROM users WHERE email='other33@example.invalid';
UPDATE users SET claim_fail_count=6,claim_suspended=1 WHERE email='hold33@example.invalid';
INSERT INTO items(user_id,category_id,item_type,title,description,occurred_at,place_description,status)
 VALUES(@owner,1,'LOST','무선 이어폰을 찾습니다','파란 케이스와 이니셜',UTC_TIMESTAMP()-INTERVAL 2 DAY,'중앙도서관','SEARCHING');
SET @lost=LAST_INSERT_ID();
INSERT INTO items(user_id,category_id,item_type,title,description,occurred_at,place_description,status)
 VALUES(@finder,1,'FOUND','도서관 무선 이어폰','열람실 좌석 아래',UTC_TIMESTAMP()-INTERVAL 1 DAY,'중앙도서관','STORED');
SET @item=LAST_INSERT_ID();
INSERT INTO items(user_id,category_id,item_type,title,place_description,status)
 VALUES(@finder,4,'FOUND','남색 장우산','학생회관','STORED');
SET @umbrella=LAST_INSERT_ID();
INSERT INTO items(user_id,category_id,item_type,title,place_description,status)
 VALUES(@finder,2,'FOUND','갈색 카드지갑','공학관','STORAGE_PENDING');
INSERT INTO item_storage(item_id,storage_location_id,storage_status,confirmed_by,received_at)
 VALUES(@item,1,'STORED',@staff,UTC_TIMESTAMP()-INTERVAL 12 HOUR),
 (@umbrella,2,'STORED',@staff,UTC_TIMESTAMP()-INTERVAL 2 HOUR);
INSERT INTO item_images(item_id,image_type,image_path) VALUES
 (@item,'PUBLIC',CONCAT('public/items/',@item,'/',REPEAT('a',32),'.jpg')),
 (@item,'PRIVATE',CONCAT('private/members/',@finder,'/items/',@item,'/',REPEAT('b',32),'.jpg'));
INSERT INTO alert_subscriptions(user_id,category_id,latitude,longitude) VALUES(@owner,1,37.5665,126.978);
INSERT INTO return_requests(found_item_id,requester_id,lost_item_id,ownership_description,status)
 VALUES(@item,@owner,@lost,'케이스 안쪽에 DA 각인','SUBMITTED');
SET @req=LAST_INSERT_ID();
INSERT INTO return_request_images(return_request_id,submitted_by,image_path)
 VALUES(@req,@owner,CONCAT('private/members/',@owner,'/evidence/',@req,'/',REPEAT('c',32),'.jpg'));
INSERT INTO return_requests(found_item_id,requester_id,ownership_description,status)
 VALUES(@item,@other,'비슷한 파란 케이스','SUBMITTED');
SET @second=LAST_INSERT_ID();
INSERT INTO return_request_history(return_request_id,changed_by,actor_type,new_status)
 VALUES(@req,@owner,'USER','SUBMITTED'),(@second,@other,'USER','SUBMITTED');
UPDATE return_requests SET status='AI_PROCESSING' WHERE id=@req;
INSERT INTO return_request_history(return_request_id,actor_type,previous_status,new_status)
 VALUES(@req,'SYSTEM','SUBMITTED','AI_PROCESSING');
INSERT INTO ai_verifications(return_request_id,attempt_no,analysis_status,model_name,input_snapshot)
 VALUES(@req,1,'PROCESSING','demo-v33',JSON_OBJECT('case','earphones'));
UPDATE ai_verifications SET analysis_status='COMPLETED',result='MATCH',completed_at=UTC_TIMESTAMP()
 WHERE return_request_id=@req AND attempt_no=1;
UPDATE return_requests SET status='ADMIN_REVIEW' WHERE id=@req;
INSERT INTO return_request_history(return_request_id,actor_type,previous_status,new_status)
 VALUES(@req,'AI','AI_PROCESSING','ADMIN_REVIEW');
CALL s32_approve(@req,@staff,'각인과 분실 장소 확인');
COMMIT;
SELECT id,title,status FROM items ORDER BY id;
SELECT id,requester_id,status FROM return_requests ORDER BY id;
