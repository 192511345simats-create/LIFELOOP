package com.lifeloop.repository;

import com.lifeloop.entity.PushSubscription;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PushSubscriptionRepository extends JpaRepository<PushSubscription, Long> {

    List<PushSubscription> findByOwnerIdAndActiveTrue(Long ownerId);

    Optional<PushSubscription> findByOwnerIdAndEndpointHash(Long ownerId, String endpointHash);

    long countByOwnerIdAndActiveTrue(Long ownerId);
}
