-- GitHub Flyway 3.2 only
SELECT DATABASE(),VERSION();
SELECT version,success FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 3;
SELECT IF(EXISTS(SELECT 1 FROM return_requests r JOIN items i ON i.id=r.found_item_id
 LEFT JOIN item_storage s ON s.stored_item_id=i.id
 WHERE r.status='APPROVED' AND (i.status NOT IN ('STORED','RETURN_IN_PROGRESS')
 OR i.deleted_at IS NOT NULL OR i.item_type<>'FOUND' OR s.received_at IS NULL OR s.confirmed_by IS NULL))
 OR EXISTS(SELECT 1 FROM return_requests r JOIN items i ON i.id=r.found_item_id
 WHERE r.status='COMPLETED' AND (i.status<>'RETURNED' OR r.completed_at IS NULL
 OR EXISTS(SELECT 1 FROM item_storage s WHERE s.stored_item_id=i.id)))
,'STOP','PASS') AS legacy_handover;
SELECT COUNT(*) AS approved_to_reserve FROM return_requests r JOIN items i ON i.id=r.found_item_id
 WHERE r.status='APPROVED' AND i.status='STORED';
