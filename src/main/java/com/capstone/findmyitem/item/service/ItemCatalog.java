package com.capstone.findmyitem.item.service;

import static com.capstone.findmyitem.common.error.ErrorCode.*;

import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.item.dto.*;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ItemCatalog implements ItemQueryService {
    private final JdbcTemplate db;
    public ItemCatalog(JdbcTemplate db) { this.db = db; }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Item(long id, long categoryId, String itemType, String title, String description,
                       LocalDateTime occurredAt, String placeDescription, BigDecimal latitude, BigDecimal longitude,
                       String status, Long publicImageId, Boolean watchFound, Long storageLocationId) {}

    public record Category(long id, String name) {}

    public List<Category> categories() {
        return db.query("SELECT id,name FROM item_categories WHERE is_active=1 ORDER BY sort_order",
                (rs, i) -> new Category(rs.getLong(1), rs.getString(2)));
    }

    public static final String PUBLIC = "i.deleted_at IS NULL AND i.status IN ('SEARCHING','STORED','RETURN_IN_PROGRESS')";
    public static final String COLUMNS = """
            i.id,i.category_id,i.item_type,i.title,i.description,i.occurred_at,i.place_description,
            i.latitude,i.longitude,i.status,i.watch_found,
            (SELECT MIN(p.image_id) FROM public_images p WHERE p.item_id=i.id) AS photo_id
            """;
    private static final String OWNER_SITE = """
            ,(SELECT s.storage_location_id FROM item_storage s WHERE s.item_id=i.id ORDER BY s.id DESC LIMIT 1) AS site_id
            """;

    public static Item row(ResultSet r, boolean owner) throws SQLException {
        String status = r.getString("status");
        boolean hasPhoto = Set.of("SEARCHING", "STORED", "RETURN_IN_PROGRESS").contains(status);
        return new Item(r.getLong("id"), r.getLong("category_id"), r.getString("item_type"),
                r.getString("title"), r.getString("description"), r.getObject("occurred_at", LocalDateTime.class),
                r.getString("place_description"), r.getBigDecimal("latitude"), r.getBigDecimal("longitude"), status,
                hasPhoto ? r.getObject("photo_id", Long.class) : null, owner ? r.getBoolean("watch_found") : null,
                owner ? r.getObject("site_id", Long.class) : null);
    }

    public List<Item> mine(long userId) {
        return db.query("SELECT " + COLUMNS + OWNER_SITE +
                        " FROM items i WHERE i.user_id=? AND i.deleted_at IS NULL ORDER BY i.id DESC",
                (rs, n) -> row(rs, true), userId);
    }

    public Item detail(long id) {
        return db.query("SELECT " + COLUMNS + " FROM items i WHERE i.id=? AND " + PUBLIC,
                (rs, n) -> row(rs, false), id).stream().findFirst().orElseThrow(() -> new BusinessException(ITEM_NOT_FOUND));
    }

    public List<Item> feed(long before, int size) {
        return db.query("SELECT " + COLUMNS + " FROM items i WHERE " + PUBLIC + " AND i.id<? ORDER BY i.id DESC LIMIT ?",
                (rs, n) -> row(rs, false), before, size);
    }

    private static final String DISTANCE = """
            12742000*ASIN(SQRT(LEAST(1,POWER(SIN(RADIANS(i.latitude-?)/2),2)
            +COS(RADIANS(i.latitude))*COS(RADIANS(?))*POWER(SIN(RADIANS(i.longitude-?)/2),2))))
            """;

    public Page<Item> search(MapItemFilter f, Pageable page, String query, boolean map) {
        if (page.isUnpaged() || page.getPageSize() > 100 || query.length() > 150) throw new BusinessException(INVALID_INPUT);
        StringBuilder where = new StringBuilder(" FROM items i WHERE " + PUBLIC);
        List<Object> args = new ArrayList<>();
        if (map) where.append(" AND i.latitude IS NOT NULL AND i.longitude IS NOT NULL");
        if (f.itemType() != null) {
            if (!Set.of("LOST", "FOUND").contains(f.itemType())) throw new BusinessException(INVALID_INPUT);
            where.append(" AND i.item_type=?"); args.add(f.itemType());
        }
        if (f.categoryId() != null) { where.append(" AND i.category_id=?"); args.add(f.categoryId()); }
        if (f.fromOccurredAt() != null) { where.append(" AND i.occurred_at>=?"); args.add(f.fromOccurredAt()); }
        if (f.toOccurredAt() != null) { where.append(" AND i.occurred_at<=?"); args.add(f.toOccurredAt()); }
        if (!query.isBlank()) {
            where.append(" AND (LOWER(i.title) LIKE ? ESCAPE '!' OR LOWER(i.place_description) LIKE ? ESCAPE '!')");
            var term = "%" + query.strip().toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
            args.add(term); args.add(term);
        }
        boolean nearby = "DISTANCE".equalsIgnoreCase(f.sort());
        if (nearby || f.radiusMeters() != null || f.latitude() != null || f.longitude() != null) {
            if (f.latitude() == null || f.longitude() == null || Math.abs(f.latitude().doubleValue()) > 90 ||
                    Math.abs(f.longitude().doubleValue()) > 180 || (f.radiusMeters() != null && f.radiusMeters() < 1))
                throw new BusinessException(INVALID_INPUT);
            where.append(" AND i.latitude IS NOT NULL AND i.longitude IS NOT NULL");
            if (f.radiusMeters() != null) {
                where.append(" AND ").append(DISTANCE).append(" <= ?");
                args.addAll(List.of(f.latitude(), f.latitude(), f.longitude(), f.radiusMeters()));
            }
        }
        long total = db.queryForObject("SELECT COUNT(*)" + where, Long.class, args.toArray());
        if (nearby) {
            where.append(" ORDER BY ").append(DISTANCE).append(",i.id DESC");
            args.addAll(List.of(f.latitude(), f.latitude(), f.longitude()));
        } else where.append(" ORDER BY i.id DESC");
        args.add(page.getPageSize()); args.add(page.getOffset());
        var rows = db.query("SELECT " + COLUMNS + where + " LIMIT ? OFFSET ?", (rs, n) -> row(rs, false), args.toArray());
        return new PageImpl<>(rows, page, total);
    }

    @Override
    public Page<MapItemInfo> searchPublicMapItems(MapItemFilter filter, Pageable page) {
        return search(filter, page, "", true).map(i -> new MapItemInfo(i.id(), i.itemType(), i.title(), i.categoryId(),
                i.latitude(), i.longitude(), i.occurredAt(), i.status(), i.publicImageId() == null ? null :
                "/api/items/" + i.id() + "/images/" + i.publicImageId()));
    }

    @Override
    public FoundItemForClaimInfo getFoundItemForClaim(Long id) {
        return db.query("SELECT id,user_id,status,deleted_at,title FROM items WHERE id=? AND item_type='FOUND'",
                (r, n) -> new FoundItemForClaimInfo(r.getLong(1), r.getLong(2), r.getString(3),
                        r.getTimestamp(4) != null, r.getString(5)), id)
                .stream().findFirst().orElseThrow(() -> new BusinessException(ITEM_NOT_FOUND));
    }

    @Override
    public ItemAdminSummaryInfo getAdminItemSummary(Long id) {
        return db.query("""
                SELECT i.id,i.item_type,i.title,i.status,
                  (SELECT COUNT(*) FROM public_images p WHERE p.item_id=i.id),
                  (SELECT COUNT(*) FROM item_images p WHERE p.item_id=i.id AND p.image_type='PRIVATE')
                FROM items i WHERE i.id=? AND i.deleted_at IS NULL
                """, (r, row) -> new ItemAdminSummaryInfo(r.getLong(1), r.getString(2), r.getString(3),
                r.getString(4), r.getInt(5), r.getInt(6)), id)
                .stream().findFirst().orElseThrow(() -> new BusinessException(ITEM_NOT_FOUND));
    }
}
