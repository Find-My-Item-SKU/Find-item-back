package com.capstone.findmyitem.inquiry;

import static com.capstone.findmyitem.common.error.ErrorCode.*;

import com.capstone.findmyitem.common.db.Inserts;
import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.item.service.ItemCatalog;
import com.capstone.findmyitem.notification.service.Inbox;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class Inquiries {
    private final JdbcTemplate db;
    private final Inserts inserts;
    private final Inbox inbox;

    public Inquiries(JdbcTemplate db, Inserts inserts, Inbox inbox) {
        this.db = db;
        this.inserts = inserts;
        this.inbox = inbox;
    }

    public record Question(@NotBlank @Size(max=150) String title, @NotBlank @Size(max=3000) String content, Long itemId) {}
    public record Answer(@NotBlank @Size(max=3000) String content) {}
    public record Entry(long id, String title, String content, String status, String reply, String itemTitle,
                        Long userId, String nickname) {}

    public long submit(long user, Question data) {
        if (data.itemId() != null && db.queryForObject("""
                SELECT COUNT(*) FROM items i WHERE i.id=? AND i.deleted_at IS NULL AND
                (i.user_id=? OR EXISTS(SELECT 1 FROM return_requests r WHERE r.found_item_id=i.id AND r.requester_id=?)
                OR
                """ + ItemCatalog.PUBLIC + ")", Integer.class, data.itemId(), user, user) != 1)
            throw new BusinessException(ITEM_NOT_FOUND);
        return inserts.insert("INSERT INTO inquiries(user_id,item_id,title,content) VALUES(?,?,?,?)",
                user, data.itemId(), data.title().strip(), data.content().strip());
    }

    @Transactional(readOnly=true)
    public List<Entry> list(long actor, boolean admin) {
        return db.query("""
                SELECT q.id,q.title,q.content,q.status,q.user_id,u.nickname,i.title AS item_title,
                (SELECT a.content FROM inquiry_replies a WHERE a.inquiry_id=q.id ORDER BY a.id DESC LIMIT 1) AS reply
                FROM inquiries q JOIN users u ON u.id=q.user_id LEFT JOIN items i ON i.id=q.item_id
                WHERE (q.user_id=? AND ?=0) OR (q.status='OPEN' AND ?=1) ORDER BY q.id DESC
                """, (rs, n) -> new Entry(rs.getLong("id"), rs.getString("title"), rs.getString("content"),
                rs.getString("status"), rs.getString("reply"), rs.getString("item_title"),
                admin ? rs.getLong("user_id") : null, admin ? rs.getString("nickname") : null), actor, admin?1:0, admin?1:0);
    }

    public void answer(long admin, long id, Answer answer) {
        var user = db.queryForList("SELECT user_id FROM inquiries WHERE id=? AND status='OPEN' FOR UPDATE", Long.class, id)
                .stream().findFirst().orElseThrow(() -> new BusinessException(INVALID_INPUT, "이미 처리된 문의예요."));
        db.update("INSERT INTO inquiry_replies(inquiry_id,author_id,content) VALUES(?,?,?)", id, admin, answer.content().strip());
        db.update("UPDATE inquiries SET status='ANSWERED' WHERE id=?", id);
        inbox.inquiryReply(user, id, db.queryForObject("SELECT title FROM inquiries WHERE id=?", String.class, id));
    }
}
