package com.capstone.findmyitem.returnrequest;

import static com.capstone.findmyitem.common.error.ErrorCode.*;

import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.item.service.ItemStatusService;
import com.capstone.findmyitem.storage.service.StorageReturnService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** H2 equivalent of s33_complete. Any failed step, including notification delivery, rolls back all changes. */
@Service
public class LocalHandover {
    private final JdbcTemplate db;
    private final ItemStatusService items;
    private final StorageReturnService storage;

    public LocalHandover(JdbcTemplate db, ItemStatusService items, StorageReturnService storage) {
        this.db = db;
        this.items = items;
        this.storage = storage;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void complete(long requestId, long admin, long recipient) {
        var itemId = db.queryForList("SELECT found_item_id FROM return_requests WHERE id=?", Long.class, requestId)
                .stream().findFirst().orElseThrow(() -> new BusinessException(RETURN_STATE_CONFLICT));
        if (!"RETURN_IN_PROGRESS".equals(items.lockFoundItemForReturn(itemId).status()))
            throw new BusinessException(RETURN_STATE_CONFLICT);
        var claim = db.queryForList("""
                SELECT lost_item_id FROM return_requests WHERE id=? AND requester_id=? AND status='APPROVED' FOR UPDATE
                """, Long.class, requestId, recipient);
        if (claim.isEmpty()) throw new BusinessException(RETURN_STATE_CONFLICT);
        storage.completeReturn(itemId, admin);
        items.markReturned(itemId);
        if (claim.getFirst() != null && db.update("""
                UPDATE items SET status='RESOLVED' WHERE id=? AND user_id=? AND item_type='LOST'
                AND status IN ('SEARCHING','RETURN_IN_PROGRESS') AND deleted_at IS NULL
                """, claim.getFirst(), recipient) != 1) throw new BusinessException(RETURN_STATE_CONFLICT);
        db.update("""
                UPDATE return_requests SET status='COMPLETED',completed_at=(
                    SELECT MAX(released_at) FROM item_storage WHERE item_id=? AND storage_status='RETURNED'
                ) WHERE id=?
                """, itemId, requestId);
        db.update("""
                INSERT INTO return_request_history(return_request_id,changed_by,actor_type,previous_status,new_status,event_type)
                VALUES(?,?,'ADMIN','APPROVED','COMPLETED','HANDOVER')
                """, requestId, admin);
        db.update("""
                INSERT INTO return_request_history(return_request_id,changed_by,actor_type,previous_status,new_status,event_type)
                SELECT id,?,'ADMIN',status,'SUPERSEDED','OTHER_CLAIM_COMPLETED' FROM return_requests
                WHERE found_item_id=? AND active_slot=1
                """, admin, itemId);
        db.update("""
                INSERT INTO notifications(user_id,item_id,return_request_id,notification_type,title,content)
                SELECT requester_id,found_item_id,id,'REQUEST_SUPERSEDED','신청 종료','물품 반환이 완료되어 신청이 종료되었습니다.'
                FROM return_requests WHERE found_item_id=? AND active_slot=1
                """, itemId);
        db.update("UPDATE return_requests SET status='SUPERSEDED' WHERE found_item_id=? AND active_slot=1", itemId);
        db.update("""
                INSERT INTO notifications(user_id,item_id,return_request_id,notification_type,title,content)
                VALUES(?,?,?,'RETURN_COMPLETED','반환 완료','물품 인계가 완료되었습니다.')
                """, recipient, itemId, requestId);
    }
}
