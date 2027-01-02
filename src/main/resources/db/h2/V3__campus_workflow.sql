ALTER TABLE users ADD COLUMN rejection_count INT NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN retry_after DATETIME NULL;
ALTER TABLE users ADD COLUMN alert_categories VARCHAR(120) NOT NULL DEFAULT '1,2';
ALTER TABLE users ADD COLUMN alert_radius INT NOT NULL DEFAULT 500;
ALTER TABLE users ADD COLUMN alert_center VARCHAR(40) NOT NULL DEFAULT '학술정보관';
ALTER TABLE users ADD COLUMN alert_latitude DECIMAL(10,7) NOT NULL DEFAULT 37.3805193;
ALTER TABLE users ADD COLUMN alert_longitude DECIMAL(10,7) NOT NULL DEFAULT 126.9267189;
ALTER TABLE items ADD COLUMN watch_found TINYINT(1) NOT NULL DEFAULT 0;
ALTER TABLE notifications ADD COLUMN item_id BIGINT UNSIGNED NULL;
ALTER TABLE notifications ADD CONSTRAINT fk_notification_item FOREIGN KEY (item_id) REFERENCES items(id);
CREATE INDEX idx_item_visible ON items (status, deleted_at, id);
CREATE INDEX idx_request_owner ON return_requests (requester_id, id);
CREATE INDEX idx_notification_inbox ON notifications (user_id, id);

INSERT IGNORE INTO item_categories (id, name, sort_order, is_active)
VALUES (7, '학생증·신분증', 7, 1);

-- Only replace the original fictitious examples. These are still demonstration sites.
UPDATE storage_locations SET name='성결관 2층 학과 사무실', public_area_label='성결관 인근',
    address='성결관 2층 학과 사무실', latitude=37.3798555, longitude=126.9287862
WHERE id=1 AND is_test_location=1 AND name='교내 행정실 A (시연용 가상 장소)';
UPDATE storage_locations SET name='학생회관 1층 보관대', public_area_label='학생회관 인근',
    address='학생회관 1층 보관대', latitude=37.3795187, longitude=126.9294785
WHERE id=2 AND is_test_location=1 AND name='학생회관 보관대 B (시연용 가상 장소)';
UPDATE storage_locations SET name='기념관 2층 학과 사무실', public_area_label='기념관 인근',
    address='기념관 2층 학과 사무실', latitude=37.3792689, longitude=126.9275368, is_available=0
WHERE id=3 AND is_test_location=1 AND name='공학관 학과사무실 C (시연용 가상 장소)';
