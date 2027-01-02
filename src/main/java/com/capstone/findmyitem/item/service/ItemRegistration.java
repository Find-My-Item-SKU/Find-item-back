package com.capstone.findmyitem.item.service;

import static com.capstone.findmyitem.common.error.ErrorCode.*;

import com.capstone.findmyitem.common.db.Inserts;
import com.capstone.findmyitem.common.domain.ItemType;
import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.image.service.PhotoStore;
import com.capstone.findmyitem.notification.service.Inbox;
import com.capstone.findmyitem.storage.service.StorageRegistrationService;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@Transactional
public class ItemRegistration {
    private final JdbcTemplate db;
    private final Inserts inserts;
    private final PhotoStore photos;
    private final StorageRegistrationService storage;
    private final Inbox inbox;

    public ItemRegistration(JdbcTemplate db, Inserts inserts, PhotoStore photos,
                            StorageRegistrationService storage, Inbox inbox) {
        this.db = db;
        this.inserts = inserts;
        this.photos = photos;
        this.storage = storage;
        this.inbox = inbox;
    }

    public record Draft(@NotNull @Positive Long categoryId, @NotBlank @Size(max=150) String title,
                        @Size(max=3000) String description, @NotNull LocalDateTime occurredAt,
                        @NotBlank @Size(max=255) String placeDescription,
                        @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
                        @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude,
                        Long storageLocationId, boolean watchFound) {}
    public record Created(long id, String status) {}
    public record Change(Boolean watchFound, Boolean resolved, @Size(max=150) String title,
                         @Size(max=3000) String description) {}

    public Created register(long userId, ItemType type, Draft data, List<MultipartFile> images) {
        boolean found = type == ItemType.FOUND;
        if (data.occurredAt().isAfter(LocalDateTime.now(ZoneId.of("Asia/Seoul")).plusMinutes(1)) ||
                data.occurredAt().getYear() < 1000 || (data.latitude() == null) != (data.longitude() == null) ||
                (data.watchFound() && (found || data.latitude() == null)) || (!found && data.storageLocationId() != null))
            throw new BusinessException(INVALID_INPUT);
        if (db.queryForObject("SELECT COUNT(*) FROM item_categories WHERE id=? AND is_active=1",
                Integer.class, data.categoryId()) != 1) throw new BusinessException(INVALID_INPUT);
        var status = found ? "STORAGE_PENDING" : "SEARCHING";
        long id = inserts.insert("""
                INSERT INTO items(user_id,category_id,item_type,title,description,occurred_at,place_description,
                                  latitude,longitude,status,watch_found) VALUES(?,?,?,?,?,?,?,?,?,?,?)
                """, userId, data.categoryId(), type.name(), data.title().strip(),
                data.description() == null ? "" : data.description().strip(), data.occurredAt(),
                data.placeDescription().strip(), data.latitude(), data.longitude(), status, data.watchFound() ? 1 : 0);
        if (found) storage.registerPending(id, data.storageLocationId(), userId);
        photos.saveItem(id, images, found);
        if (!found) inbox.published(id);
        return new Created(id, status);
    }

    private record Editable(String status, boolean located) {}

    private Editable editable(long id, long userId) {
        var item = db.query("""
                SELECT status,latitude FROM items WHERE id=? AND user_id=? AND deleted_at IS NULL FOR UPDATE
                """, (r, n) -> new Editable(r.getString(1), r.getObject(2) != null), id, userId)
                .stream().findFirst().orElseThrow(() -> new BusinessException(ITEM_NOT_FOUND));
        if (!"SEARCHING".equals(item.status()) && !"STORAGE_PENDING".equals(item.status()))
            throw new BusinessException(ITEM_NOT_RETURNABLE, "이미 처리된 게시물은 수정할 수 없어요.");
        return item;
    }

    private void checkHandover(long id) {
        // editable() locks the lost item, just as approval does. An approved link must remain resolvable.
        if (db.queryForObject("SELECT COUNT(*) FROM return_requests WHERE lost_item_id=? AND status='APPROVED'",
                Integer.class, id) > 0)
            throw new BusinessException(RETURN_STATE_CONFLICT, "수령 대기 중인 분실글은 물품을 인계할 때 완료돼요.");
    }

    public void change(long id, long userId, Change data) {
        var item = editable(id, userId);
        boolean resolved = Boolean.TRUE.equals(data.resolved());
        if (resolved) checkHandover(id);
        if ((data.title() != null && data.title().isBlank()) || (data.watchFound() != null && !item.located())
                || ((data.watchFound() != null || resolved) && !"SEARCHING".equals(item.status())))
            throw new BusinessException(INVALID_INPUT);
        db.update("""
                UPDATE items SET title=COALESCE(?,title),description=COALESCE(?,description),
                                 watch_found=COALESCE(?,watch_found),status=? WHERE id=?
                """, data.title() == null ? null : data.title().strip(), data.description(),
                resolved ? Integer.valueOf(0) : data.watchFound() == null ? null : Integer.valueOf(data.watchFound() ? 1 : 0),
                resolved ? "RESOLVED" : item.status(), id);
    }

    public void delete(long id, long userId) {
        editable(id, userId);
        checkHandover(id);
        photos.removeItemOnCommit(id);
        db.update("DELETE FROM item_storage WHERE item_id=? AND storage_status='PENDING'", id);
        db.update("UPDATE items SET deleted_at=CURRENT_TIMESTAMP,watch_found=0 WHERE id=?", id);
    }
}
