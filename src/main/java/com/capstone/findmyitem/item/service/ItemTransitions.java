package com.capstone.findmyitem.item.service;

import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.common.error.ErrorCode;
import com.capstone.findmyitem.item.dto.FoundItemForReturnInfo;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ItemTransitions implements ItemStatusService {
    private final JdbcTemplate db;
    public ItemTransitions(JdbcTemplate db) { this.db = db; }

    @Override
    public FoundItemForReturnInfo lockFoundItemForReturn(Long id) {
        return db.query("""
                SELECT id,status,user_id FROM items
                WHERE id=? AND item_type='FOUND' AND deleted_at IS NULL FOR UPDATE
                """, (rs, row) -> new FoundItemForReturnInfo(rs.getLong(1), rs.getString(2), rs.getLong(3)), id)
                .stream().findFirst().orElseThrow(() -> new BusinessException(ErrorCode.ITEM_NOT_FOUND));
    }

    private void advance(Long id, String expected, String next) {
        if (db.update("""
                UPDATE items SET status=? WHERE id=? AND status=? AND item_type='FOUND' AND deleted_at IS NULL
                """, next, id, expected) != 1) throw new BusinessException(ErrorCode.RETURN_STATE_CONFLICT);
    }

    @Override public void markStored(Long id) { advance(id, "STORAGE_PENDING", "STORED"); }
    @Override public void markReturnInProgress(Long id) { advance(id, "STORED", "RETURN_IN_PROGRESS"); }
    @Override public void markReturned(Long id) { advance(id, "RETURN_IN_PROGRESS", "RETURNED"); }
}
