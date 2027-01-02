package com.capstone.findmyitem.returnrequest;

import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.common.error.ErrorCode;
import java.sql.SQLException;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The first three routines participate in the caller's transaction. v3.3 owns its two commits. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class ClaimProcedures {
    private final JdbcTemplate db;

    public ClaimProcedures(JdbcTemplate db) { this.db = db; }

    public long reapply(long item, long user, long previous, String description) {
        // JdbcTemplate uses the same transaction-bound connection for the CALL and its OUT parameter.
        call("CALL s08_reapply(?,?,?,?,@fmi_new_request)", item, user, previous, description);
        Long id = db.queryForObject("SELECT @fmi_new_request", Long.class);
        if (id == null) throw new BusinessException(ErrorCode.RETURN_STATE_CONFLICT);
        return id;
    }

    public void reject(long id, long admin, String reason, Claims.Rejection type, boolean counted) {
        call("CALL s08_reject(?,?,?,?,?)", id, admin, reason, type.name(), counted ? 1 : 0);
    }

    public void approve(long id, long admin, String note) {
        call("CALL s32_approve(?,?,?)", id, admin, note);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void complete(long id, long admin, long recipient) {
        call("CALL s33_complete(?,?,?)", id, admin, recipient);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void release(long user, long admin, String reason) {
        call("CALL s33_release(?,?,?)", user, admin, reason);
    }

    private void call(String sql, Object... args) {
        try {
            db.update(sql, args);
        } catch (DataAccessException ex) {
            // Translate explicit business-rule signals only. Infrastructure failures must remain visible.
            if (ex.getMostSpecificCause() instanceof SQLException cause && "45000".equals(cause.getSQLState()))
                throw new BusinessException(ErrorCode.RETURN_STATE_CONFLICT);
            throw ex;
        }
    }
}
