package com.capstone.findmyitem.storage.domain;

import com.capstone.findmyitem.common.domain.StorageStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "item_storage")
public class ItemStorage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "item_id", nullable = false)
    private Long itemId;

    @Column(name = "storage_location_id", nullable = false)
    private Long storageLocationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "storage_status", nullable = false, length = 30)
    private StorageStatus storageStatus = StorageStatus.PENDING;

    @Column(name = "private_pickup_note", length = 500)
    private String privatePickupNote;

    @Column(name = "confirmed_by")
    private Long confirmedBy;

    @Column(name = "selected_at", nullable = false)
    private LocalDateTime selectedAt;

    @Column(name = "received_at")
    private LocalDateTime receivedAt;

    @Column(name = "released_by")
    private Long releasedBy;

    @Column(name = "released_at")
    private LocalDateTime releasedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected ItemStorage() {
    }

    public ItemStorage(Long itemId, Long storageLocationId, StorageStatus storageStatus) {
        this.itemId = itemId;
        this.storageLocationId = storageLocationId;
        this.storageStatus = storageStatus != null ? storageStatus : StorageStatus.PENDING;
    }

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (this.selectedAt == null) {
            this.selectedAt = now;
        }
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Long getItemId() {
        return itemId;
    }

    public Long getStorageLocationId() {
        return storageLocationId;
    }

    public StorageStatus getStorageStatus() {
        return storageStatus;
    }

    public String getPrivatePickupNote() {
        return privatePickupNote;
    }

    public Long getConfirmedBy() {
        return confirmedBy;
    }

    public LocalDateTime getSelectedAt() {
        return selectedAt;
    }

    public LocalDateTime getReceivedAt() {
        return receivedAt;
    }

    public LocalDateTime getReleasedAt() {
        return releasedAt;
    }

    public void confirmArrival(Long adminUserId, String privatePickupNote) {
        this.storageStatus = StorageStatus.STORED;
        this.confirmedBy = adminUserId;
        this.receivedAt = LocalDateTime.now();
        if (privatePickupNote != null) {
            this.privatePickupNote = privatePickupNote;
        }
    }

    public void markReturned(Long admin) {
        this.releasedBy = admin;
        this.storageStatus = StorageStatus.RETURNED;
        this.releasedAt = LocalDateTime.now(java.time.ZoneOffset.UTC).withNano(0);
    }
}
