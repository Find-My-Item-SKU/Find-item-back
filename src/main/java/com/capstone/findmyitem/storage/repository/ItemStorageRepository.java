package com.capstone.findmyitem.storage.repository;

import com.capstone.findmyitem.storage.domain.ItemStorage;
import java.util.Optional;
import com.capstone.findmyitem.common.domain.StorageStatus;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ItemStorageRepository extends JpaRepository<ItemStorage, Long> {
    Optional<ItemStorage> findFirstByItemIdAndStorageStatusAndReleasedAtIsNull(Long itemId, StorageStatus status);
    Optional<ItemStorage> findTopByItemIdOrderByIdDesc(Long itemId);
}
