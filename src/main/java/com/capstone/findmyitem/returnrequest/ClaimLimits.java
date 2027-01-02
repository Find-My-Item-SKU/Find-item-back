package com.capstone.findmyitem.returnrequest;

import static com.capstone.findmyitem.common.error.ErrorCode.*;

import com.capstone.findmyitem.common.error.BusinessException;
import java.time.*;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ClaimLimits {
    private final JdbcTemplate db;

    public ClaimLimits(JdbcTemplate db) { this.db = db; }

    public record Limits(int rejected, Instant retryAfter, boolean blocked) {
        boolean restricted() { return blocked || (retryAfter != null && retryAfter.isAfter(Instant.now())); }
    }
    public record Blocked(long userId, String nickname, int rejected, boolean suspended, Instant retryAfter) {}

    public Limits get(long userId) { return read(userId, false); }

    private static Instant utc(LocalDateTime time) { return time == null ? null : time.toInstant(ZoneOffset.UTC); }

    private Limits read(long userId, boolean lock) {
        return db.query("""
                SELECT claim_fail_count,claim_timeout_until,claim_suspended FROM users
                WHERE id=? AND deleted_at IS NULL AND account_status='ACTIVE'
                """ + (lock ? " FOR UPDATE" : ""), (rs, i) ->
                new Limits(rs.getInt(1), utc(rs.getObject(2, LocalDateTime.class)), rs.getBoolean(3)), userId)
                .stream().findFirst().orElseThrow(() -> new BusinessException(USER_NOT_AVAILABLE));
    }

    @Transactional
    public void check(long userId) {
        if (read(userId, true).restricted()) throw new BusinessException(CLAIM_LIMIT);
    }

    public List<Blocked> blocked() {
        return db.query("""
                SELECT id,nickname,claim_fail_count,claim_suspended,claim_timeout_until FROM users
                WHERE (claim_suspended=1 OR claim_timeout_until>?) AND deleted_at IS NULL
                  AND account_status='ACTIVE' ORDER BY id
                """, (rs, i) -> new Blocked(rs.getLong(1), rs.getString(2), rs.getInt(3),
                rs.getBoolean(4), utc(rs.getObject(5, LocalDateTime.class))), LocalDateTime.now(ZoneOffset.UTC));
    }

    // H2 equivalents of the MySQL penalty and release routines. Only counted decisions reach here.
    @Transactional
    public void countRejection(long userId) {
        var previous = read(userId, true);
        int next = previous.rejected() + 1;
        Instant until = previous.retryAfter();
        if (next == 3) until = Instant.now().plusSeconds(600);
        if (next >= 6) until = null;
        db.update("UPDATE users SET claim_fail_count=?,claim_timeout_until=?,claim_suspended=? WHERE id=?",
                next, until == null ? null : LocalDateTime.ofInstant(until, ZoneOffset.UTC),
                next >= 6 || previous.blocked() ? 1 : 0, userId);
    }

    @Transactional
    public void release(long userId, long admin, String reason) {
        if (!read(userId, true).restricted()) throw new BusinessException(RETURN_STATE_CONFLICT);
        db.update("""
                INSERT INTO claim_release_history(user_id,admin_id,previous_count,previous_timeout,
                                                  previous_suspended,reason,released_at)
                SELECT id,?,claim_fail_count,claim_timeout_until,claim_suspended,?,? FROM users WHERE id=?
                """, admin, reason, LocalDateTime.now(ZoneOffset.UTC), userId);
        db.update("UPDATE users SET claim_fail_count=0,claim_timeout_until=NULL,claim_suspended=0 WHERE id=?", userId);
    }
}
