package com.capstone.findmyitem.notification.service;

import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.common.error.ErrorCode;
import com.capstone.findmyitem.geo.Distance;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class Inbox implements NotificationService {
    private final JdbcTemplate db;

    public Inbox(JdbcTemplate db) { this.db = db; }

    public record Notice(long id, Long itemId, Long requestId, Long inquiryId, String type, String title,
                         String content, boolean read, LocalDateTime createdAt) {}
    public record Preferences(@NotNull @Size(max=7) Set<@NotNull @Min(1) @Max(7) Integer> categories,
                              int radius, @NotBlank @Size(max=40) String center,
                              @NotNull @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
                              @NotNull @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude) {}

    public List<Notice> list(long userId) {
        return db.query("""
                SELECT n.*,COALESCE(n.item_id,r.found_item_id) AS target
                FROM notifications n LEFT JOIN return_requests r ON r.id=n.return_request_id
                WHERE n.user_id=? ORDER BY n.id DESC LIMIT 100
                """, (r, i) -> new Notice(r.getLong("id"), r.getObject("target", Long.class),
                r.getObject("return_request_id", Long.class), r.getObject("inquiry_id", Long.class),
                r.getString("notification_type"), r.getString("title"), r.getString("content"),
                r.getBoolean("is_read"), r.getObject("created_at", LocalDateTime.class)), userId);
    }

    @Transactional
    public void markRead(long userId, long through, boolean all) {
        String op = all ? "<=" : "=";
        db.update("UPDATE notifications SET is_read=1,read_at=CURRENT_TIMESTAMP WHERE user_id=? AND is_read=0 AND id" + op + "?",
                userId, through);
    }

    public Preferences preferences(long userId) {
        var categories = new TreeSet<Integer>();
        var rows = db.query("""
                SELECT a.category_id,a.is_active,
                       CASE WHEN a.is_active=1 THEN a.radius_m ELSE u.alert_radius END AS radius,
                       u.alert_center,CASE WHEN a.is_active=1 THEN a.latitude ELSE u.alert_latitude END AS latitude,
                       CASE WHEN a.is_active=1 THEN a.longitude ELSE u.alert_longitude END AS longitude
                FROM users u LEFT JOIN alert_subscriptions a ON a.user_id=u.id
                WHERE u.id=? ORDER BY a.is_active DESC,a.id DESC
                """, (r, i) -> {
            String name = r.getString("alert_center");
            if (r.getBoolean("is_active")) categories.add(r.getInt("category_id"));
            // A saved empty choice differs from a new account with the initial two categories.
            if (name == null && r.getObject("category_id") == null) categories.addAll(Set.of(1,2));
            return new Preferences(categories, r.getInt("radius"), name == null ? "학술정보관" : name,
                    r.getBigDecimal("latitude"), r.getBigDecimal("longitude"));
        }, userId);
        return rows.getFirst();
    }

    @Transactional
    public void save(long userId, Preferences prefs) {
        if (!Set.of(100, 300, 500, 1000).contains(prefs.radius())) throw new BusinessException(ErrorCode.INVALID_INPUT);
        db.update("""
                UPDATE users SET alert_radius=?,alert_center=?,alert_latitude=?,alert_longitude=? WHERE id=?
                """, prefs.radius(), prefs.center().strip(), prefs.latitude(), prefs.longitude(), userId);
        var existing = new HashMap<Integer,Long>();
        db.query("""
                SELECT category_id,MAX(id) FROM alert_subscriptions WHERE user_id=? AND category_id BETWEEN 1 AND 7
                GROUP BY category_id
                """, rs -> { existing.put(rs.getInt(1), rs.getLong(2)); }, userId);
        db.update("UPDATE alert_subscriptions SET is_active=0 WHERE user_id=? AND category_id BETWEEN 1 AND 7", userId);
        for (var category : prefs.categories()) {
            if (existing.containsKey(category)) {
                db.update("UPDATE alert_subscriptions SET latitude=?,longitude=?,radius_m=?,is_active=1 WHERE id=?",
                        prefs.latitude(), prefs.longitude(), prefs.radius(), existing.get(category));
            } else {
                db.update("""
                        INSERT INTO alert_subscriptions(user_id,category_id,latitude,longitude,radius_m)
                        VALUES(?,?,?,?,?)
                        """, userId, category, prefs.latitude(), prefs.longitude(), prefs.radius());
            }
        }
    }

    @Override
    @Transactional
    public void createReturnStatusNotice(Long userId, Long requestId, String type, String title, String message) {
        db.update("""
                INSERT INTO notifications(user_id,return_request_id,notification_type,title,content) VALUES(?,?,?,?,?)
                """, userId, requestId, type, title, message);
    }

    @Transactional
    public void inquiryReply(long userId, long inquiryId, String title) {
        db.update("""
                INSERT INTO notifications(user_id,inquiry_id,notification_type,title,content)
                VALUES(?,?,'INQUIRY_REPLY','문의에 답변이 도착했어요',?)
                """, userId, inquiryId, title);
    }

    @Transactional
    public void itemNotice(long userId, long itemId, String type, String title, String content) {
        db.update("INSERT INTO notifications(user_id,item_id,notification_type,title,content) VALUES(?,?,?,?,?)",
                userId, itemId, type, title, content);
    }

    private record Match(long userId, String title, String loss, int meters) {}

    // Run once per publication. A watched loss takes priority over the user's general radius.
    @Transactional
    public void published(long itemId) {
        var matches = db.query("""
                SELECT u.id,COALESCE(a.radius_m,u.alert_radius) AS radius,
                       COALESCE(a.latitude,u.alert_latitude) AS center_lat,
                       COALESCE(a.longitude,u.alert_longitude) AS center_lon,
                       (a.id IS NOT NULL OR (u.alert_center IS NULL AND p.category_id IN (1,2)
                           AND NOT EXISTS (SELECT 1 FROM alert_subscriptions sub WHERE sub.user_id=u.id))) AS interested,
                       p.title,p.latitude,p.longitude,l.title AS loss,l.latitude AS loss_lat,l.longitude AS loss_lng
                FROM items p JOIN users u ON u.id<>p.user_id AND u.account_status='ACTIVE' AND u.deleted_at IS NULL
                LEFT JOIN alert_subscriptions a ON a.user_id=u.id AND a.category_id=p.category_id AND a.is_active=1
                LEFT JOIN items l ON p.item_type='FOUND' AND l.user_id=u.id AND l.item_type='LOST'
                     AND l.category_id=p.category_id AND l.status='SEARCHING' AND l.watch_found=1
                     AND l.deleted_at IS NULL AND l.latitude IS NOT NULL AND l.longitude IS NOT NULL
                WHERE p.id=? AND p.latitude IS NOT NULL AND p.longitude IS NOT NULL
                  AND (a.id IS NOT NULL OR l.id IS NOT NULL OR (u.alert_center IS NULL AND p.category_id IN (1,2)))
                  AND NOT EXISTS (SELECT 1 FROM notifications n WHERE n.user_id=u.id AND n.nearby_item_id=p.id)
                """, (rs, row) -> {
            double lat = rs.getDouble("latitude"), lon = rs.getDouble("longitude");
            int radius = rs.getInt("radius");
            String loss = rs.getString("loss");
            int distance = Distance.meters(lat, lon, rs.getDouble("loss_lat"), rs.getDouble("loss_lng"));
            if (loss == null || distance > radius) {
                if (!rs.getBoolean("interested")) return null;
                distance = Distance.meters(lat, lon, rs.getDouble("center_lat"), rs.getDouble("center_lon"));
                if (distance > radius) return null;
                loss = null;
            }
            return new Match(rs.getLong("id"), rs.getString("title"), loss, distance);
        }, itemId);
        var best = new HashMap<Long, Match>();
        for (var next : matches) {
            if (next == null) continue;
            best.merge(next.userId(), next, (a, b) -> {
                if ((a.loss() == null) != (b.loss() == null)) return a.loss() != null ? a : b;
                return a.meters() <= b.meters() ? a : b;
            });
        }
        best.values().forEach(m -> itemNotice(m.userId(), itemId, "NEARBY_CATEGORY_MATCH", m.title(),
                (m.loss() == null ? "관심 지역에 새 글이 등록됐어요" : "‘" + m.loss() + "’과 같은 종류의 습득물이에요")
                        + " · 약 " + m.meters() + "m"));
    }
}
