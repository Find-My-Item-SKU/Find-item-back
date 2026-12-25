package com.capstone.findmyitem.storage.repository;

import com.capstone.findmyitem.storage.domain.ItemStorage;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ItemStorageRepository extends JpaRepository<ItemStorage, Long> {
    Optional<ItemStorage> findTopByItemIdOrderByIdDesc(Long itemId);
}
