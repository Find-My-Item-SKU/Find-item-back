package com.capstone.findmyitem.location.service;

import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.common.error.ErrorCode;
import com.capstone.findmyitem.location.dto.PickupLocationInfo;
import com.capstone.findmyitem.location.dto.StorageLocationInfo;
import com.capstone.findmyitem.common.db.Inserts;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CampusLocations implements LocationService {
    private final JdbcTemplate db;
    private final Inserts inserts;
    public CampusLocations(JdbcTemplate db, Inserts inserts) {
        this.db = db;
        this.inserts = inserts;
    }

    public record Site(long id, String name, String publicAreaLabel, String address, String openingHours,
                       BigDecimal latitude, BigDecimal longitude, boolean available, boolean testLocation) {}

    public record NewSite(@NotBlank @Size(max=120) String name, @NotBlank @Size(max=120) String publicAreaLabel,
                          @NotBlank @Size(max=255) String address, @NotBlank @Size(max=150) String openingHours,
                          @NotNull @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
                          @NotNull @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude,
                          boolean available) {}
    public record Change(@NotBlank @Size(max=150) String openingHours, @NotNull Boolean available) {}

    @Transactional
    public long add(NewSite body) {
        if (db.queryForObject("SELECT COUNT(*) FROM storage_locations WHERE name=?", Integer.class, body.name().strip())>0)
            throw new BusinessException(ErrorCode.INVALID_INPUT, "이미 등록된 장소 이름이에요.");
        return inserts.insert("""
                INSERT INTO storage_locations(name,public_area_label,address,opening_hours,latitude,longitude,
                                               is_available,is_test_location) VALUES(?,?,?,?,?,?,?,1)
                """, body.name().strip(), body.publicAreaLabel().strip(), body.address().strip(),
                body.openingHours().strip(), body.latitude(), body.longitude(), body.available() ? 1 : 0);
    }

    @Transactional
    public void update(long id, Change change) {
        if (db.queryForList("SELECT id FROM storage_locations WHERE id=? FOR UPDATE", Long.class, id).isEmpty())
            throw new BusinessException(ErrorCode.STORAGE_LOCATION_UNAVAILABLE);
        if (!change.available() && db.queryForObject("""
                SELECT COUNT(*) FROM item_storage WHERE storage_location_id=? AND storage_status='PENDING'
                """, Integer.class, id) > 0)
            throw new BusinessException(ErrorCode.INVALID_INPUT, "입고 대기 중인 물품을 먼저 처리해 주세요.");
        db.update("UPDATE storage_locations SET opening_hours=?,is_available=? WHERE id=?",
                change.openingHours().strip(), change.available() ? 1 : 0, id);
    }

    public List<Site> list() {
        return db.query("SELECT * FROM storage_locations ORDER BY id", (rs, i) ->
                new Site(rs.getLong("id"), rs.getString("name"), rs.getString("public_area_label"),
                        rs.getString("address"), rs.getString("opening_hours"), rs.getBigDecimal("latitude"),
                        rs.getBigDecimal("longitude"), rs.getBoolean("is_available"), rs.getBoolean("is_test_location")));
    }

    public Site get(long id) {
        return list().stream().filter(s -> s.id() == id).findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.STORAGE_LOCATION_UNAVAILABLE));
    }

    @Override
    @Transactional
    public StorageLocationInfo requireSelectable(Long id) {
        if (id == null) throw new BusinessException(ErrorCode.STORAGE_LOCATION_UNAVAILABLE);
        return db.query("""
                SELECT name,public_area_label,is_test_location FROM storage_locations WHERE id=? AND is_available=1 FOR UPDATE
                """, (rs, i) -> new StorageLocationInfo(id, rs.getString(1), rs.getString(2), true, rs.getBoolean(3)), id)
                .stream().findFirst().orElseThrow(() -> new BusinessException(ErrorCode.STORAGE_LOCATION_UNAVAILABLE));
    }

    @Override
    public PickupLocationInfo getPickupLocationForApprovedRequest(Long id) {
        var s = get(id);
        return new PickupLocationInfo(id, s.name(), s.address(), s.openingHours(), s.latitude(), s.longitude());
    }
}
