package com.koshly.goal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SavingsGoalRepository extends JpaRepository<SavingsGoal, UUID> {

    List<SavingsGoal> findByUserIdOrderByNameAsc(String userId);

    Optional<SavingsGoal> findByIdAndUserId(UUID id, String userId);

    long countByUserId(String userId);

    /** Moves this user's goals from one label to another before the first is deleted (see AccountRepository.moveLabel). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update SavingsGoal g set g.labelId = :to where g.userId = :userId and g.labelId = :from")
    int moveLabel(@Param("userId") String userId, @Param("from") UUID from, @Param("to") UUID to);
}
