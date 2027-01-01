-- GitHub Flyway 3.1 only. All four counts must be zero.
SELECT DATABASE(),VERSION();
SELECT version,success FROM flyway_schema_history ORDER BY installed_rank DESC LIMIT 3;
SELECT 'duplicate_winners' AS issue, COUNT(*) AS violations FROM (SELECT found_item_id FROM return_requests WHERE status IN ('APPROVED','COMPLETED') GROUP BY found_item_id HAVING COUNT(*)>1) t
UNION ALL
SELECT 'bad_prior' AS issue, COUNT(*) AS violations FROM (SELECT r.id FROM return_requests r LEFT JOIN return_requests p ON p.id=r.previous_request_id WHERE r.previous_request_id IS NOT NULL AND (p.id IS NULL OR p.id>=r.id OR p.requester_id<>r.requester_id OR p.found_item_id<>r.found_item_id OR p.status NOT IN ('SUPERSEDED','REJECTED'))) t
UNION ALL
SELECT 'duplicate_stock' AS issue, COUNT(*) AS violations FROM (SELECT item_id FROM item_storage WHERE storage_status='STORED' AND released_at IS NULL GROUP BY item_id HAVING COUNT(*)>1) t
UNION ALL
SELECT 'empty_image_path' AS issue, COUNT(*) AS violations FROM (SELECT id FROM return_request_images WHERE NULLIF(TRIM(image_path),'') IS NULL) t;
