package com.capstone.findmyitem.returnrequest;

import static com.capstone.findmyitem.common.domain.ReturnRequestStatus.*;
import static com.capstone.findmyitem.common.error.ErrorCode.*;

import com.capstone.findmyitem.auth.service.AuthorizationService;
import com.capstone.findmyitem.common.db.Database;
import com.capstone.findmyitem.common.db.Inserts;
import com.capstone.findmyitem.common.domain.ReturnRequestStatus;
import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.image.service.PhotoStore;
import com.capstone.findmyitem.item.dto.FoundItemForReturnInfo;
import com.capstone.findmyitem.item.service.ItemStatusService;
import com.capstone.findmyitem.notification.service.NotificationService;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class Claims {
    private final JdbcTemplate db;
    private final Database database;
    private final Inserts inserts;
    private final ItemStatusService items;
    private final ClaimLimits limits;
    private final ClaimProcedures sql;
    private final AuthorizationService auth;
    private final PhotoStore photos;
    private final NotificationService notices;

    public Claims(JdbcTemplate db, Database database, Inserts inserts, ItemStatusService items, ClaimLimits limits,
                  ClaimProcedures sql, AuthorizationService auth, PhotoStore photos, NotificationService notices) {
        this.db = db;
        this.database = database;
        this.inserts = inserts;
        this.items = items;
        this.limits = limits;
        this.sql = sql;
        this.auth = auth;
        this.photos = photos;
        this.notices = notices;
    }

    public record Submission(@NotBlank @Size(max=3000) String ownershipDescription,
                             @NotNull LocalDateTime lostAt, @NotBlank @Size(max=255) String lostPlace,
                             @Positive Long previousRequestId, @Positive Long lostItemId) {}
    public enum Rejection {
        INSUFFICIENT_EVIDENCE, INFORMATION_MISMATCH, FALSE_CLAIM, REPEATED_ABUSE;

        boolean allows(boolean counted) {
            return switch (this) {
                case INSUFFICIENT_EVIDENCE -> !counted;
                case INFORMATION_MISMATCH -> true;
                case FALSE_CLAIM, REPEATED_ABUSE -> counted;
            };
        }
    }
    public record Decision(@Size(max=500) String note, boolean confirmed,
                           Rejection rejectionType, Boolean countsTowardLimit, @Positive Long recipientId) {}
    public record Result(long id, ReturnRequestStatus status) {}
    private record Request(long id, long requester, ReturnRequestStatus status, Long lostItemId) {}

    private void verify(long itemId, Submission data) {
        var foundAt = db.queryForObject("SELECT occurred_at FROM items WHERE id=?", LocalDateTime.class, itemId);
        var lastDay = foundAt == null ? LocalDate.now(ZoneId.of("Asia/Seoul")) : foundAt.toLocalDate();
        if (data.lostAt().getYear() < 1000 || data.lostAt().toLocalDate().isAfter(lastDay))
            throw new BusinessException(INVALID_INPUT, "분실 날짜를 확인해 주세요.");
    }

    private void checkStored(FoundItemForReturnInfo item) {
        if ("STORAGE_PENDING".equals(item.status())) throw new BusinessException(STORAGE_NOT_CONFIRMED);
        if (!"STORED".equals(item.status())) throw new BusinessException(ITEM_NOT_RETURNABLE);
        if (db.queryForList("""
                SELECT id FROM item_storage WHERE stored_item_id=? AND confirmed_by IS NOT NULL
                AND received_at IS NOT NULL FOR UPDATE
                """, Long.class, item.itemId()).isEmpty()) throw new BusinessException(STORAGE_NOT_CONFIRMED);
    }

    private void verifyLoss(Long lossId, long user) {
        if (lossId != null && db.queryForList("""
                SELECT id FROM items WHERE id=? AND user_id=? AND item_type='LOST'
                AND status='SEARCHING' AND deleted_at IS NULL FOR UPDATE
                """, Long.class, lossId, user).isEmpty())
            throw new BusinessException(RETURN_STATE_CONFLICT, "연결한 분실글이 아직 찾는 중인지 확인해 주세요.");
        if (lossId != null && db.queryForObject(
                "SELECT COUNT(*) FROM return_requests WHERE lost_item_id=? AND status='APPROVED'", Integer.class, lossId) > 0)
            throw new BusinessException(RETURN_STATE_CONFLICT, "이미 다른 물품의 인계를 기다리는 분실글이에요.");
    }

    private void history(long id, Long actor, String role, ReturnRequestStatus before, ReturnRequestStatus after,
                         String note) {
        db.update("""
                INSERT INTO return_request_history(return_request_id,changed_by,actor_type,previous_status,new_status,note)
                VALUES(?,?,?,?,?,?)
                """, id, actor, role, before == null ? null : before.name(), after.name(), note);
    }

    public Result submit(long itemId, long userId, Submission data, List<MultipartFile> images) {
        var item = items.lockFoundItemForReturn(itemId);
        if (item.ownerUserId() == userId) throw new BusinessException(SELF_CLAIM_NOT_ALLOWED);
        checkStored(item);
        verify(itemId, data);
        limits.check(userId);
        var previous = db.query("""
                SELECT id,status FROM return_requests WHERE found_item_id=? AND requester_id=?
                ORDER BY id DESC LIMIT 1 FOR UPDATE
                """, (r, n) -> new Request(r.getLong(1), userId, ReturnRequestStatus.valueOf(r.getString(2)), null),
                itemId, userId).stream().findFirst().orElse(null);
        // Reject retries based on a stale screen, including double taps on the first submission.
        if (!Objects.equals(previous == null ? null : previous.id(), data.previousRequestId())
                || previous != null && !previous.status().canStartReapplication())
            throw new BusinessException(RETURN_STATE_CONFLICT);
        verifyLoss(data.lostItemId(), userId);
        String description = data.ownershipDescription().strip();
        long id;
        if (database.mysql() && previous != null) {
            id = sql.reapply(itemId, userId, previous.id(), description);
        } else {
            if (previous != null && previous.status().canBeReplacedOnReapply()) {
                db.update("UPDATE return_requests SET status='SUPERSEDED' WHERE id=?", previous.id());
                history(previous.id(), userId, "USER", previous.status(), SUPERSEDED, "새 신청으로 교체");
            }
            id = inserts.insert("""
                    INSERT INTO return_requests(found_item_id,requester_id,ownership_description,status,previous_request_id)
                    VALUES(?,?,?,'SUBMITTED',?)
                    """, itemId, userId, description, data.previousRequestId());
            history(id, userId, "USER", null, SUBMITTED, null);
        }
        photos.saveEvidence(id, images);
        db.update("""
                UPDATE return_requests SET lost_at=?,lost_place=?,lost_item_id=?,status='ADMIN_REVIEW' WHERE id=?
                """, data.lostAt(), data.lostPlace().strip(), data.lostItemId(), id);
        history(id, null, "SYSTEM", SUBMITTED, ADMIN_REVIEW, "관리자 직접 심사");
        return new Result(id, ADMIN_REVIEW);
    }

    private FoundItemForReturnInfo lockItem(long requestId) {
        var itemId = db.queryForList("SELECT found_item_id FROM return_requests WHERE id=?", Long.class, requestId)
                .stream().findFirst().orElseThrow(() -> new BusinessException(RETURN_REQUEST_NOT_FOUND));
        return items.lockFoundItemForReturn(itemId);
    }

    private Request lockRequest(long id) {
        return db.query("SELECT requester_id,status,lost_item_id FROM return_requests WHERE id=? FOR UPDATE",
                (r, n) -> new Request(id, r.getLong(1), ReturnRequestStatus.valueOf(r.getString(2)),
                        r.getObject(3, Long.class)), id).stream().findFirst()
                .orElseThrow(() -> new BusinessException(RETURN_REQUEST_NOT_FOUND));
    }

    public Result supplement(long id, long userId, Submission data, List<MultipartFile> images) {
        var item = lockItem(id);
        var request = lockRequest(id);
        if (request.requester() != userId) throw new BusinessException(RETURN_REQUEST_NOT_FOUND);
        if (request.status() != ADDITIONAL_INFO) throw new BusinessException(RETURN_STATE_CONFLICT);
        if (data.previousRequestId() != null || data.lostItemId() != null) throw new BusinessException(INVALID_INPUT);
        checkStored(item);
        limits.check(userId);
        verify(item.itemId(), data);
        if (images.isEmpty() && db.queryForObject("""
                SELECT COUNT(*) FROM return_requests WHERE id=? AND ownership_description=? AND lost_place=?
                AND CAST(lost_at AS DATE)=?
                """, Integer.class, id, data.ownershipDescription().strip(), data.lostPlace().strip(),
                data.lostAt().toLocalDate()) > 0)
            throw new BusinessException(INVALID_INPUT, "설명을 보완하거나 사진을 추가해 주세요.");
        // Preserve the last version before replacing it. A text edit alone has no image or storage key.
        db.update("""
                INSERT INTO return_request_history(return_request_id,changed_by,actor_type,previous_status,new_status,
                                                   event_type,note)
                SELECT id,requester_id,'USER','ADDITIONAL_INFO','ADMIN_REVIEW','EVIDENCE_REVISED',ownership_description
                FROM return_requests WHERE id=?
                """, id);
        db.update("""
                UPDATE return_requests SET ownership_description=?,lost_at=?,lost_place=?,status='ADMIN_REVIEW',
                evidence_version=evidence_version+1,reviewed_by=NULL,review_note=NULL,reviewed_at=NULL WHERE id=?
                """, data.ownershipDescription().strip(), data.lostAt(), data.lostPlace().strip(), id);
        photos.saveEvidence(id, images);
        return new Result(id, ADMIN_REVIEW);
    }

    public Result review(long id, long admin, ReturnRequestStatus next, Decision decision) {
        auth.requireAdmin(admin);
        var item = lockItem(id);
        var current = lockRequest(id);
        if (current.requester() == admin) throw new BusinessException(FORBIDDEN, "자신의 신청은 직접 심사할 수 없어요.");
        if (current.status() != ADMIN_REVIEW) throw new BusinessException(RETURN_STATE_CONFLICT);
        checkStored(item);
        String note = decision.note() == null ? "" : decision.note().strip();
        if (next != APPROVED && note.isBlank()) throw new BusinessException(INVALID_INPUT, "사유를 입력해 주세요.");
        switch (next) {
            case ADDITIONAL_INFO -> {
                decide(current, admin, ADDITIONAL_INFO, note);
                notices.createReturnStatusNotice(current.requester(), id, next.name(), "추가 증빙 요청", note);
            }
            case REJECTED -> reject(current, admin, note, decision);
            case APPROVED -> {
                if (!decision.confirmed()) throw new BusinessException(INVALID_INPUT, "신청 내용 확인이 필요해요.");
                verifyLoss(current.lostItemId(), current.requester());
                var instructions = "승인 화면에서 수령 장소를 확인하세요.";
                if (database.mysql()) {
                    sql.approve(id, admin, instructions); // s33_reserve changes the item exactly once.
                } else {
                    decide(current, admin, APPROVED, instructions);
                    items.markReturnInProgress(item.itemId());
                }
                notices.createReturnStatusNotice(current.requester(), id, next.name(), "반환 신청 승인", instructions);
            }
            default -> throw new BusinessException(INVALID_INPUT);
        }
        return new Result(id, next);
    }

    private void reject(Request request, long admin, String reason, Decision decision) {
        var kind = decision.rejectionType();
        var counted = decision.countsTowardLimit();
        if (kind == null || counted == null || !kind.allows(counted))
            throw new BusinessException(INVALID_INPUT, "거절 유형과 제한 횟수 포함 여부를 확인해 주세요.");
        if (database.mysql()) {
            sql.reject(request.id(), admin, reason, kind, counted);
            return;
        }
        db.update("""
                UPDATE return_requests SET status='REJECTED',review_note=?,reviewed_by=?,reviewed_at=? WHERE id=?
                """, reason, admin, LocalDateTime.now(ZoneOffset.UTC), request.id());
        db.update("""
                INSERT INTO return_request_history(return_request_id,changed_by,actor_type,previous_status,new_status,
                                                   note,rejection_type,counts_toward_limit)
                VALUES(?,?,'ADMIN','ADMIN_REVIEW','REJECTED',?,?,?)
                """, request.id(), admin, reason, kind.name(), counted ? 1 : 0);
        if (counted) limits.countRejection(request.requester());
        notices.createReturnStatusNotice(request.requester(), request.id(), "REQUEST_REJECTED", "반환 신청 결과",
                "내 신청에서 결과를 확인해 주세요.");
    }

    private void decide(Request request, long admin, ReturnRequestStatus next, String note) {
        var at = LocalDateTime.now(ZoneOffset.UTC);
        db.update("""
                UPDATE return_requests SET status=?,review_note=?,reviewed_by=?,reviewed_at=?,approved_at=? WHERE id=?
                """, next.name(), note, admin, at, next == APPROVED ? at : null, request.id());
        history(request.id(), admin, "ADMIN", request.status(), next, note);
    }
}
