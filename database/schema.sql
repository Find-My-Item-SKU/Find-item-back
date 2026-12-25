-- =============================================================================
-- 내 물건을 찾아줘 (Find My Item) — MySQL 8.x 14개 핵심 테이블 스키마 (V1)
-- 규칙:
-- 1. 모든 PK/FK 정수 식별자는 BIGINT UNSIGNED 로 통일
-- 2. InnoDB 엔진 및 utf8mb4_0900_ai_ci 콜레이션 사용
-- 3. 기존 데이터를 파괴하는 DROP DATABASE / DROP TABLE 절대 금지 (IF NOT EXISTS 사용)
-- =============================================================================

-- 1. users (소유: T1 김민서)
CREATE TABLE IF NOT EXISTS users (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    email VARCHAR(190) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    nickname VARCHAR(60) NOT NULL,
    role VARCHAR(20) NOT NULL DEFAULT 'USER' COMMENT 'USER, ADMIN',
    account_status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE, SUSPENDED, WITHDRAWN',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted_at DATETIME NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_users_email (email),
    KEY idx_users_status (account_status, deleted_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 2. item_categories (소유: T3 황서현)
CREATE TABLE IF NOT EXISTS item_categories (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    name VARCHAR(60) NOT NULL,
    sort_order INT NOT NULL DEFAULT 0,
    is_active TINYINT(1) NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_item_categories_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 3. items (소유: T3 황서현)
CREATE TABLE IF NOT EXISTS items (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    category_id BIGINT UNSIGNED NOT NULL,
    item_type VARCHAR(20) NOT NULL COMMENT 'LOST, FOUND',
    title VARCHAR(150) NOT NULL,
    description TEXT NOT NULL,
    color VARCHAR(40) NULL,
    occurred_at DATETIME NOT NULL,
    place_description VARCHAR(255) NOT NULL,
    latitude DECIMAL(10, 7) NULL,
    longitude DECIMAL(10, 7) NULL,
    status VARCHAR(30) NOT NULL COMMENT 'LOST: SEARCHING, RETURN_IN_PROGRESS, RESOLVED / FOUND: REGISTERED, STORAGE_PENDING, STORED, RETURN_IN_PROGRESS, RETURNED, TRANSFERRED',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted_at DATETIME NULL,
    PRIMARY KEY (id),
    KEY idx_items_type_status_created (item_type, status, deleted_at, created_at DESC),
    KEY idx_items_category (category_id, item_type, status),
    KEY idx_items_user (user_id, deleted_at),
    KEY idx_items_geo (latitude, longitude),
    CONSTRAINT fk_items_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_items_category FOREIGN KEY (category_id) REFERENCES item_categories (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 4. item_images (소유: T3 황서현)
CREATE TABLE IF NOT EXISTS item_images (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    item_id BIGINT UNSIGNED NOT NULL,
    image_path VARCHAR(500) NOT NULL,
    image_type VARCHAR(20) NOT NULL COMMENT 'PUBLIC, PRIVATE',
    sort_order INT NOT NULL DEFAULT 0,
    mime_type VARCHAR(80) NOT NULL DEFAULT 'image/jpeg',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_item_images_item_type (item_id, image_type, sort_order),
    CONSTRAINT fk_item_images_item FOREIGN KEY (item_id) REFERENCES items (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 5. storage_locations (소유: T4 방준식)
CREATE TABLE IF NOT EXISTS storage_locations (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    name VARCHAR(120) NOT NULL,
    public_area_label VARCHAR(120) NOT NULL,
    address VARCHAR(255) NOT NULL,
    latitude DECIMAL(10, 7) NOT NULL,
    longitude DECIMAL(10, 7) NOT NULL,
    opening_hours VARCHAR(150) NOT NULL,
    is_available TINYINT(1) NOT NULL DEFAULT 1,
    is_test_location TINYINT(1) NOT NULL DEFAULT 1,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_storage_locations_available (is_available)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 6. item_storage (소유: T1 김민서)
CREATE TABLE IF NOT EXISTS item_storage (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    item_id BIGINT UNSIGNED NOT NULL,
    storage_location_id BIGINT UNSIGNED NOT NULL,
    storage_status VARCHAR(30) NOT NULL COMMENT 'SELECTED, PENDING, STORED, RETURNED, TRANSFERRED',
    private_pickup_note VARCHAR(500) NULL,
    confirmed_by BIGINT UNSIGNED NULL,
    selected_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    received_at DATETIME NULL,
    released_at DATETIME NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_item_storage_item_status (item_id, storage_status),
    KEY idx_item_storage_location (storage_location_id, storage_status),
    CONSTRAINT fk_item_storage_item FOREIGN KEY (item_id) REFERENCES items (id),
    CONSTRAINT fk_item_storage_location FOREIGN KEY (storage_location_id) REFERENCES storage_locations (id),
    CONSTRAINT fk_item_storage_confirmed_by FOREIGN KEY (confirmed_by) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 7. return_requests (소유: T5 방영식)
-- 정책 D06: 동일 회원이 동일 습득물에 재신청 시 기존 미승인 신청(및 자식 행)을 제거 후 재생성하므로 (found_item_id, requester_id) UNIQUE 유지
CREATE TABLE IF NOT EXISTS return_requests (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    found_item_id BIGINT UNSIGNED NOT NULL,
    requester_id BIGINT UNSIGNED NOT NULL,
    lost_item_id BIGINT UNSIGNED NULL,
    ownership_description TEXT NOT NULL,
    lost_at DATETIME NULL,
    lost_place VARCHAR(255) NULL,
    status VARCHAR(30) NOT NULL COMMENT 'SUBMITTED, AI_PROCESSING, ADMIN_REVIEW, ADDITIONAL_INFO, APPROVED, REJECTED, COMPLETED',
    reviewed_by BIGINT UNSIGNED NULL,
    review_note TEXT NULL,
    reviewed_at DATETIME NULL,
    approved_at DATETIME NULL,
    completed_at DATETIME NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_return_requests_found_requester (found_item_id, requester_id),
    KEY idx_return_requests_found_status (found_item_id, status),
    KEY idx_return_requests_requester (requester_id, created_at DESC),
    KEY idx_return_requests_status (status, created_at DESC),
    CONSTRAINT fk_return_requests_found_item FOREIGN KEY (found_item_id) REFERENCES items (id),
    CONSTRAINT fk_return_requests_requester FOREIGN KEY (requester_id) REFERENCES users (id),
    CONSTRAINT fk_return_requests_lost_item FOREIGN KEY (lost_item_id) REFERENCES items (id),
    CONSTRAINT fk_return_requests_reviewed_by FOREIGN KEY (reviewed_by) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 8. return_request_images (소유: T5 방영식)
CREATE TABLE IF NOT EXISTS return_request_images (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    return_request_id BIGINT UNSIGNED NOT NULL,
    image_path VARCHAR(500) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_return_request_images_req (return_request_id),
    CONSTRAINT fk_return_request_images_req FOREIGN KEY (return_request_id) REFERENCES return_requests (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 9. ai_verifications (소유: T5 방영식)
CREATE TABLE IF NOT EXISTS ai_verifications (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    return_request_id BIGINT UNSIGNED NOT NULL,
    analysis_status VARCHAR(20) NOT NULL COMMENT 'PROCESSING, COMPLETED, FAILED',
    result VARCHAR(20) NULL COMMENT 'MATCH, MISMATCH, UNCERTAIN or NULL',
    reasoning TEXT NULL,
    model_name VARCHAR(100) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at DATETIME NULL,
    PRIMARY KEY (id),
    KEY idx_ai_verifications_req (return_request_id, created_at DESC),
    CONSTRAINT fk_ai_verifications_req FOREIGN KEY (return_request_id) REFERENCES return_requests (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 10. return_request_history (소유: T5 방영식)
CREATE TABLE IF NOT EXISTS return_request_history (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    return_request_id BIGINT UNSIGNED NOT NULL,
    changed_by BIGINT UNSIGNED NULL,
    actor_type VARCHAR(20) NOT NULL COMMENT 'USER, ADMIN, SYSTEM, AI',
    previous_status VARCHAR(30) NULL,
    new_status VARCHAR(30) NOT NULL,
    note VARCHAR(500) NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_return_request_history_req (return_request_id, created_at ASC),
    CONSTRAINT fk_return_request_history_req FOREIGN KEY (return_request_id) REFERENCES return_requests (id) ON DELETE CASCADE,
    CONSTRAINT fk_return_request_history_actor FOREIGN KEY (changed_by) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 11. inquiries (소유: T5 방영식)
CREATE TABLE IF NOT EXISTS inquiries (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    item_id BIGINT UNSIGNED NULL,
    return_request_id BIGINT UNSIGNED NULL,
    title VARCHAR(150) NOT NULL,
    content TEXT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN, ANSWERED, CLOSED',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_inquiries_user (user_id, created_at DESC),
    KEY idx_inquiries_status (status, created_at DESC),
    CONSTRAINT fk_inquiries_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_inquiries_item FOREIGN KEY (item_id) REFERENCES items (id),
    CONSTRAINT fk_inquiries_return_request FOREIGN KEY (return_request_id) REFERENCES return_requests (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 12. inquiry_replies (소유: T5 방영식)
CREATE TABLE IF NOT EXISTS inquiry_replies (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    inquiry_id BIGINT UNSIGNED NOT NULL,
    author_id BIGINT UNSIGNED NOT NULL,
    content TEXT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_inquiry_replies_inquiry (inquiry_id, created_at ASC),
    CONSTRAINT fk_inquiry_replies_inquiry FOREIGN KEY (inquiry_id) REFERENCES inquiries (id) ON DELETE CASCADE,
    CONSTRAINT fk_inquiry_replies_author FOREIGN KEY (author_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 13. reports (소유: T5 방영식)
CREATE TABLE IF NOT EXISTS reports (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    reporter_id BIGINT UNSIGNED NOT NULL,
    item_id BIGINT UNSIGNED NOT NULL,
    reason_type VARCHAR(40) NOT NULL,
    details TEXT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING, REVIEWED, DISMISSED',
    reviewed_by BIGINT UNSIGNED NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reviewed_at DATETIME NULL,
    PRIMARY KEY (id),
    KEY idx_reports_status (status, created_at DESC),
    KEY idx_reports_item (item_id),
    CONSTRAINT fk_reports_reporter FOREIGN KEY (reporter_id) REFERENCES users (id),
    CONSTRAINT fk_reports_item FOREIGN KEY (item_id) REFERENCES items (id),
    CONSTRAINT fk_reports_reviewed_by FOREIGN KEY (reviewed_by) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 14. notifications (소유: T1 김민서)
CREATE TABLE IF NOT EXISTS notifications (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    return_request_id BIGINT UNSIGNED NULL,
    inquiry_id BIGINT UNSIGNED NULL,
    notification_type VARCHAR(40) NOT NULL,
    title VARCHAR(150) NOT NULL,
    content VARCHAR(500) NOT NULL,
    is_read TINYINT(1) NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    read_at DATETIME NULL,
    PRIMARY KEY (id),
    KEY idx_notifications_user_read (user_id, is_read, created_at DESC),
    CONSTRAINT fk_notifications_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_notifications_return_request FOREIGN KEY (return_request_id) REFERENCES return_requests (id) ON DELETE SET NULL,
    CONSTRAINT fk_notifications_inquiry FOREIGN KEY (inquiry_id) REFERENCES inquiries (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
