package com.capstone.findmyitem.report;

import static com.capstone.findmyitem.common.error.ErrorCode.*;

import com.capstone.findmyitem.common.db.Inserts;
import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.image.service.PhotoStore;
import com.capstone.findmyitem.item.service.ItemCatalog;
import com.capstone.findmyitem.notification.service.Inbox;
import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class Reports {
    private final JdbcTemplate db;
    private final Inserts inserts;
    private final Inbox inbox;
    private final PhotoStore photos;

    public Reports(JdbcTemplate db, Inserts inserts, Inbox inbox, PhotoStore photos) {
        this.db = db;
        this.inserts = inserts;
        this.inbox = inbox;
        this.photos = photos;
    }

    public enum Reason { PRIVACY, FALSE_POST, DUPLICATE, OTHER }
    public enum Resolution { REVIEWED, HIDE_PHOTO, DISMISSED }
    public record NewReport(@NotNull Reason reasonType, @NotBlank @Size(max=1500) String details) {}
    public record Decision(@NotNull Resolution action) {}
    public record Entry(long id, long itemId, String title, String reasonType, String details, boolean hasPhoto) {}

    public long submit(long item, long user, NewReport data) {
        long owner = db.queryForList("SELECT i.user_id FROM items i WHERE i.id=? AND " + ItemCatalog.PUBLIC +
                " FOR UPDATE", Long.class, item).stream().findFirst().orElseThrow(() -> new BusinessException(ITEM_NOT_FOUND));
        if (owner == user) throw new BusinessException(INVALID_INPUT, "본인의 게시물은 신고할 수 없어요.");
        if (db.queryForObject("SELECT COUNT(*) FROM reports WHERE reporter_id=? AND item_id=? AND status='PENDING'",
                Integer.class, user, item) != 0)
            throw new BusinessException(INVALID_INPUT, "이미 접수한 신고를 검토하고 있어요.");
        return inserts.insert("INSERT INTO reports(item_id,reporter_id,reason_type,details) VALUES(?,?,?,?)",
                item, user, data.reasonType().name(), data.details().strip());
    }

    @Transactional(readOnly = true)
    public List<Entry> pending() {
        return db.query("""
                SELECT r.id,r.item_id,i.title,r.reason_type,r.details,
                    EXISTS(SELECT 1 FROM public_images p WHERE p.item_id=i.id) AS has_photo
                FROM reports r JOIN items i ON i.id=r.item_id WHERE r.status='PENDING' ORDER BY r.id
                """, (r, n) -> new Entry(r.getLong(1), r.getLong(2), r.getString(3), r.getString(4),
                        r.getString(5), r.getBoolean(6)));
    }

    private record Target(long item, long reporter, long owner) {}

    public void decide(long admin, long id, Decision body) {
        var target = db.query("""
                SELECT r.item_id,r.reporter_id,i.user_id FROM reports r JOIN items i ON i.id=r.item_id
                WHERE r.id=? AND r.status='PENDING' FOR UPDATE
                """, (r, n) -> new Target(r.getLong(1),r.getLong(2),r.getLong(3)), id).stream().findFirst()
                .orElseThrow(() -> new BusinessException(INVALID_INPUT, "이미 처리된 신고예요."));
        if (target.owner()==admin || target.reporter()==admin)
            throw new BusinessException(FORBIDDEN, "관련된 신고는 다른 관리자가 처리해야 해요.");
        if (body.action()==Resolution.HIDE_PHOTO) {
            photos.hidePublic(target.item());
            inbox.itemNotice(target.owner(), target.item(), "PHOTO_HIDDEN", "공개 사진을 비공개로 전환했어요",
                    "게시물은 유지돼요. 자세한 사항은 관리자에게 문의해 주세요.");
        }
        boolean dismissed=body.action()==Resolution.DISMISSED;
        db.update("UPDATE reports SET status=?,reviewed_by=?,reviewed_at=CURRENT_TIMESTAMP WHERE id=?",
                dismissed?"DISMISSED":"REVIEWED",admin,id);
        inbox.itemNotice(target.reporter(),target.item(),"REPORT_RESULT","신고 검토를 마쳤어요",
                dismissed?"추가 조치 없이 검토를 마쳤어요.":"관리자가 신고 내용을 확인했어요.");
    }
}
