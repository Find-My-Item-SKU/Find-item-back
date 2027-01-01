USE fmi_review_v33;
SELECT i.title,i.status,s.storage_status,s.released_at,u.nickname AS staff
 FROM items i LEFT JOIN item_storage s ON s.item_id=i.id LEFT JOIN users u ON u.id=s.released_by ORDER BY i.id;
SELECT u.nickname,r.status,r.completed_at,h.previous_status,h.new_status,h.event_type
 FROM return_requests r JOIN users u ON u.id=r.requester_id
 JOIN return_request_history h ON h.return_request_id=r.id ORDER BY h.id;
SELECT u.nickname,n.notification_type,n.title FROM notifications n JOIN users u ON u.id=n.user_id ORDER BY n.id;
SELECT u.nickname,a.nickname AS staff,h.reason,h.previous_count,u.claim_fail_count,h.released_at
 FROM claim_release_history h JOIN users u ON u.id=h.user_id JOIN users a ON a.id=h.admin_id;
SET @example_item=(SELECT MIN(found_item_id) FROM return_requests);
SET @stored=(SELECT MIN(stored_item_id) FROM item_storage);
EXPLAIN SELECT id FROM return_requests WHERE found_item_id=@example_item AND status='COMPLETED';
EXPLAIN SELECT id FROM item_storage WHERE stored_item_id=@stored;
