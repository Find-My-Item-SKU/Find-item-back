package com.capstone.findmyitem.returnrequest;

import static com.capstone.findmyitem.common.error.ErrorCode.*;

import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.item.service.ItemCatalog;
import com.capstone.findmyitem.location.dto.PickupLocationInfo;
import com.capstone.findmyitem.location.service.LocationService;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ClaimReader {
    private final JdbcTemplate db;
    private final LocationService sites;

    public ClaimReader(JdbcTemplate db, LocationService sites) {
        this.db = db;
        this.sites = sites;
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Claim(long id, ItemCatalog.Item item, String status, String ownershipDescription,
                        LocalDateTime lostAt, String lostPlace, String reviewNote,
                        Long storageLocationId, String privatePickupNote, List<Long> evidenceIds,
                        List<Long> privateImageIds, Integer rejectionCount, String requesterNickname,
                        boolean ownRequest, long requesterId, Long previousRequestId, Long lostItemId,
                        String rejectionType, Boolean countsTowardLimit) {}
    public record Pickup(PickupLocationInfo location, String privatePickupNote) {}

    public Pickup pickup(long requestId, long actor) {
        record Site(long id, String note) {}
        var site = db.query("""
                SELECT s.storage_location_id,s.private_pickup_note FROM return_requests r
                JOIN items i ON i.id=r.found_item_id JOIN item_storage s ON s.stored_item_id=i.id
                WHERE r.id=? AND r.requester_id=? AND r.status='APPROVED'
                AND i.status='RETURN_IN_PROGRESS' AND i.deleted_at IS NULL
                AND s.confirmed_by IS NOT NULL AND s.received_at IS NOT NULL
                """, (r, n) -> new Site(r.getLong(1), r.getString(2)), requestId, actor).stream().findFirst()
                .orElseThrow(() -> new BusinessException(RETURN_REQUEST_NOT_FOUND));
        return new Pickup(sites.getPickupLocationForApprovedRequest(site.id()), site.note());
    }

    public Claim get(long id, long actor, boolean admin) {
        return fetch(actor, admin, id, false).stream().findFirst()
                .orElseThrow(() -> new BusinessException(RETURN_REQUEST_NOT_FOUND));
    }

    public List<Claim> mine(long actor) { return fetch(actor, false, null, false); }
    public List<Claim> queue(long actor) { return fetch(actor, true, null, false); }

    public List<Claim> latest(long actor) { return fetch(actor, false, null, true); }

    private List<Claim> fetch(long actor, boolean admin, Long id, boolean latest) {
        String scope = admin ? "1=1" : "r.requester_id=?";
        if (admin && id == null) scope = """
                ((r.status IN ('ADMIN_REVIEW','ADDITIONAL_INFO') AND i.status='STORED')
                  OR (r.status='APPROVED' AND i.status='RETURN_IN_PROGRESS'))
                """;
        if (latest) scope += " AND NOT EXISTS (SELECT 1 FROM return_requests newer "
                + "WHERE newer.requester_id=r.requester_id AND newer.found_item_id=r.found_item_id AND newer.id>r.id)";
        var args = new ArrayList<Object>();
        if (!admin) args.add(actor);
        if (id != null) { scope += " AND r.id=?"; args.add(id); }
        var proofs = new HashMap<Long,List<Long>>();
        var privatePhotos = new HashMap<Long,List<Long>>();
        var rows = db.query("SELECT " + ItemCatalog.COLUMNS + """
                ,r.id AS claim_id,r.status AS claim_status,r.ownership_description,r.lost_at,r.lost_place,
                r.review_note,r.requester_id,r.previous_request_id,r.lost_item_id,s.storage_location_id,s.private_pickup_note,
                u.claim_fail_count,u.nickname,h.rejection_type,h.counts_toward_limit
                FROM return_requests r JOIN users u ON u.id=r.requester_id JOIN items i ON i.id=r.found_item_id
                LEFT JOIN item_storage s ON s.stored_item_id=i.id AND s.received_at IS NOT NULL AND s.confirmed_by IS NOT NULL
                LEFT JOIN return_request_history h ON h.id=(SELECT MAX(hist.id) FROM return_request_history hist
                    WHERE hist.return_request_id=r.id AND hist.new_status='REJECTED')
                WHERE i.deleted_at IS NULL AND
                """ + scope + " ORDER BY r.id DESC", (rs, n) -> {
            String status = rs.getString("claim_status");
            boolean approved = "APPROVED".equals(status) && "RETURN_IN_PROGRESS".equals(rs.getString("status"));
            long claimId = rs.getLong("claim_id");
            var item = ItemCatalog.row(rs, false);
            return new Claim(claimId, item, status, rs.getString("ownership_description"),
                    rs.getObject("lost_at", LocalDateTime.class), rs.getString("lost_place"), rs.getString("review_note"),
                    approved ? rs.getObject("storage_location_id", Long.class) : null,
                    approved ? rs.getString("private_pickup_note") : null,
                    proofs.computeIfAbsent(claimId, k -> new ArrayList<>()),
                    admin ? privatePhotos.computeIfAbsent(item.id(), k -> new ArrayList<>()) : null,
                    admin ? rs.getInt("claim_fail_count") : null, admin ? rs.getString("nickname") : null,
                    rs.getLong("requester_id") == actor, rs.getLong("requester_id"),
                    rs.getObject("previous_request_id", Long.class), rs.getObject("lost_item_id", Long.class),
                    rs.getString("rejection_type"), rs.getObject("counts_toward_limit") == null ? null :
                    rs.getBoolean("counts_toward_limit"));
        }, args.toArray());
        loadIds(proofs, """
                SELECT e.return_request_id,e.id FROM return_request_images e JOIN return_requests r ON r.id=e.return_request_id
                WHERE e.return_request_id IN (:ids) AND e.image_path IS NOT NULL AND e.submitted_by=r.requester_id ORDER BY e.id
                """);
        loadIds(privatePhotos, "SELECT item_id,id FROM item_images WHERE item_id IN (:ids) AND image_type='PRIVATE' AND deleted_at IS NULL ORDER BY sort_order,id");
        return rows;
    }

    private void loadIds(Map<Long,List<Long>> target, String sql) {
        if (target.isEmpty()) return;
        new NamedParameterJdbcTemplate(db).query(sql, Map.of("ids", target.keySet()),
                rs -> { target.get(rs.getLong(1)).add(rs.getLong(2)); });
    }
}
