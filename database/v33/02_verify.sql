SELECT DATABASE(), VERSION();
SELECT table_type,COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name<>'flyway_schema_history' GROUP BY table_type;
SELECT COUNT(*) AS triggers_expected_15 FROM information_schema.triggers WHERE trigger_schema=DATABASE();
SELECT routine_name FROM information_schema.routines WHERE routine_schema=DATABASE();
SELECT 'duplicate_winners' AS issue, COUNT(*) AS violations FROM (SELECT found_item_id FROM return_requests WHERE status IN ('APPROVED','COMPLETED') GROUP BY found_item_id HAVING COUNT(*)>1) t
UNION ALL
SELECT 'bad_prior' AS issue, COUNT(*) AS violations FROM (SELECT r.id FROM return_requests r LEFT JOIN return_requests p ON p.id=r.previous_request_id WHERE r.previous_request_id IS NOT NULL AND (p.id IS NULL OR p.id>=r.id OR p.requester_id<>r.requester_id OR p.found_item_id<>r.found_item_id OR p.status NOT IN ('SUPERSEDED','REJECTED'))) t
UNION ALL
SELECT 'duplicate_stock' AS issue, COUNT(*) AS violations FROM (SELECT item_id FROM item_storage WHERE storage_status='STORED' AND released_at IS NULL GROUP BY item_id HAVING COUNT(*)>1) t
UNION ALL
SELECT 'empty_image_path' AS issue, COUNT(*) AS violations FROM (SELECT id FROM return_request_images WHERE NULLIF(TRIM(image_path),'') IS NULL) t;
SELECT COUNT(*) AS active_without_confirmed_stock FROM return_requests r LEFT JOIN item_storage s
 ON s.stored_item_id=r.found_item_id AND s.received_at IS NOT NULL AND s.confirmed_by IS NOT NULL
 WHERE r.active_slot=1 AND s.id IS NULL;
SELECT COUNT(*) AS legacy_unclassified FROM return_request_history WHERE new_status='REJECTED' AND rejection_type IS NULL;

SELECT COUNT(*) AS business_columns FROM information_schema.columns c JOIN information_schema.tables t
 ON t.table_schema=c.table_schema AND t.table_name=c.table_name
 WHERE c.table_schema=DATABASE() AND t.table_type='BASE TABLE' AND c.table_name<>'flyway_schema_history';
SELECT COUNT(*) AS foreign_keys FROM information_schema.referential_constraints WHERE constraint_schema=DATABASE();
SELECT COUNT(*) AS wrong_handover_state FROM return_requests r JOIN items i ON i.id=r.found_item_id
 WHERE (r.status='COMPLETED' AND i.status<>'RETURNED') OR (r.status='APPROVED' AND i.status<>'RETURN_IN_PROGRESS');
SELECT COUNT(*) AS active_after_return FROM return_requests r JOIN items i ON i.id=r.found_item_id
 WHERE i.status='RETURNED' AND r.active_slot=1;
