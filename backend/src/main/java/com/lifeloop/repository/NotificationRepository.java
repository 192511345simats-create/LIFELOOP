package com.lifeloop.repository;

import com.lifeloop.entity.Notification;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    List<Notification> findTop50ByOwnerIdOrderByCreatedAtDesc(Long ownerId);

    Optional<Notification> findByIdAndOwnerId(Long id, Long ownerId);

    boolean existsByDedupeKey(String dedupeKey);

    long countByOwnerIdAndReadFalse(Long ownerId);

    @Modifying
    @Query("UPDATE Notification n SET n.read = true, n.deliveryStatus = com.lifeloop.enums.NotificationDeliveryStatus.READ, n.readAt = :now WHERE n.owner.id = :ownerId AND n.read = false")
    int markAllReadForOwner(@Param("ownerId") Long ownerId, @Param("now") Instant now);
}
