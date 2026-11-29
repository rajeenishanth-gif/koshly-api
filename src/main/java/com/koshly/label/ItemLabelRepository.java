package com.koshly.label;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ItemLabelRepository extends JpaRepository<ItemLabel, UUID> {

    List<ItemLabel> findByUserIdOrderByNameAsc(String userId);

    Optional<ItemLabel> findByIdAndUserId(UUID id, String userId);

    boolean existsByIdAndUserId(UUID id, String userId);

    long countByUserId(String userId);

    boolean existsByUserIdAndNameIgnoreCase(String userId, String name);
}
