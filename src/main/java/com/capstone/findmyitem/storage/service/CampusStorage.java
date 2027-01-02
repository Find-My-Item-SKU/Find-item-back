package com.capstone.findmyitem.storage.service;

import static com.capstone.findmyitem.common.error.ErrorCode.*;

import com.capstone.findmyitem.auth.service.AuthorizationService;
import com.capstone.findmyitem.common.domain.StorageStatus;
import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.image.service.PhotoStore;
import com.capstone.findmyitem.item.service.ItemCatalog;
import com.capstone.findmyitem.item.service.ItemStatusService;
import com.capstone.findmyitem.location.service.LocationService;
import com.capstone.findmyitem.notification.service.Inbox;
import com.capstone.findmyitem.storage.domain.ItemStorage;
import com.capstone.findmyitem.storage.dto.CurrentStorageInfo;
import com.capstone.findmyitem.storage.dto.StoragePendingInfo;
import com.capstone.findmyitem.storage.repository.ItemStorageRepository;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class CampusStorage implements StorageRegistrationService, StorageReadService, StorageReturnService {
    private final JdbcTemplate db;
    private final ItemStorageRepository records;
    private final LocationService sites;
    private final ItemStatusService items;
    private final AuthorizationService auth;
    private final PhotoStore photos;
    private final Inbox inbox;

    public CampusStorage(JdbcTemplate db, ItemStorageRepository records, LocationService sites, ItemStatusService items,
                         AuthorizationService auth, PhotoStore photos, Inbox inbox) {
        this.db = db;
        this.records = records;
        this.sites = sites;
        this.items = items;
        this.auth = auth;
        this.photos = photos;
        this.inbox = inbox;
    }

    @Override
    public StoragePendingInfo registerPending(Long itemId, Long site, Long owner) {
        var item = items.lockFoundItemForReturn(itemId);
        if (!item.ownerUserId().equals(owner)) throw new BusinessException(FORBIDDEN);
        if (!"STORAGE_PENDING".equals(item.status()) || records.findTopByItemIdOrderByIdDesc(itemId).isPresent())
            throw new BusinessException(RETURN_STATE_CONFLICT);
        sites.requireSelectable(site);
        var pending = records.saveAndFlush(new ItemStorage(itemId, site, StorageStatus.PENDING));
        return new StoragePendingInfo(pending.getId(), itemId, "PENDING");
    }

    private ItemStorage record(Long itemId) {
        return records.findFirstByItemIdAndStorageStatusAndReleasedAtIsNull(itemId, StorageStatus.STORED)
                .or(() -> records.findTopByItemIdOrderByIdDesc(itemId))
                .orElseThrow(() -> new BusinessException(STORAGE_NOT_CONFIRMED));
    }

    @Override
    @Transactional(readOnly = true)
    public CurrentStorageInfo getCurrentStorage(Long itemId) {
        var s = record(itemId);
        return new CurrentStorageInfo(s.getId(), s.getStorageLocationId(), s.getStorageStatus().name(), s.getPrivatePickupNote());
    }

    public record Pending(long storageRecordId, long storageLocationId, ItemCatalog.Item item, List<Long> privateImageIds) {}

    @Transactional(readOnly = true)
    public List<Pending> pending() {
        var byItem = new HashMap<Long, List<Long>>();
        db.query("""
                SELECT p.item_id,p.id FROM item_images p JOIN items i ON i.id=p.item_id
                WHERE i.status='STORAGE_PENDING' AND i.deleted_at IS NULL AND p.image_type='PRIVATE' AND p.deleted_at IS NULL
                ORDER BY p.sort_order,p.id
                """, rs -> { byItem.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getLong(2)); });
        return db.query("SELECT " + ItemCatalog.COLUMNS + """
                ,s.id AS record_id,s.storage_location_id AS location FROM items i JOIN item_storage s ON s.item_id=i.id
                WHERE s.storage_status='PENDING' AND i.status='STORAGE_PENDING' AND i.deleted_at IS NULL ORDER BY s.id
                """, (r, row) -> new Pending(r.getLong("record_id"), r.getLong("location"), ItemCatalog.row(r, false),
                byItem.getOrDefault(r.getLong("id"), List.of())));
    }

    public void confirm(long id, long admin, Long publicPhoto, String pickupNote) {
        auth.requireAdmin(admin);
        var itemId = db.queryForList("SELECT item_id FROM item_storage WHERE id=?", Long.class, id)
                .stream().findFirst().orElseThrow(() -> new BusinessException(STORAGE_NOT_CONFIRMED));
        var item = items.lockFoundItemForReturn(itemId);
        if (!"STORAGE_PENDING".equals(item.status())) throw new BusinessException(RETURN_STATE_CONFLICT);
        var storage = record(itemId);
        if (storage.getId() != id || storage.getStorageStatus() != StorageStatus.PENDING)
            throw new BusinessException(STORAGE_NOT_CONFIRMED);
        sites.requireSelectable(storage.getStorageLocationId());
        photos.selectPublic(itemId, publicPhoto);
        storage.confirmArrival(admin, pickupNote);
        items.markStored(itemId);
        records.flush();
        inbox.itemNotice(item.ownerUserId(), itemId, "STORED", "입고가 확인됐어요", "등록한 습득물이 공개됐어요.");
        inbox.published(itemId);
    }

    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void completeReturn(Long itemId, Long admin) {
        auth.requireAdmin(admin);
        var item = items.lockFoundItemForReturn(itemId);
        var storage = record(itemId);
        if (!"RETURN_IN_PROGRESS".equals(item.status()) || storage.getStorageStatus() != StorageStatus.STORED)
            throw new BusinessException(RETURN_STATE_CONFLICT);
        if (storage.getReceivedAt() == null || storage.getConfirmedBy() == null || storage.getReleasedAt() != null)
            throw new BusinessException(STORAGE_NOT_CONFIRMED);
        storage.markReturned(admin);
        records.flush();
    }
}
