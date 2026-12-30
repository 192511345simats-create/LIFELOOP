package com.lifeloop.repository;

import com.lifeloop.entity.VaultCredential;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Every query enforces strict ownerId scoping for user-data isolation.
 */
public interface VaultCredentialRepository extends JpaRepository<VaultCredential, Long> {
    List<VaultCredential> findByOwnerIdOrderByServiceNameAscUpdatedAtDesc(Long ownerId);
    Optional<VaultCredential> findByIdAndOwnerId(Long id, Long ownerId);
    boolean existsByOwnerIdAndServiceNameIgnoreCaseAndUsernameFingerprint(
            Long ownerId, String serviceName, String usernameFingerprint
    );
    boolean existsByOwnerIdAndServiceNameIgnoreCaseAndUsernameFingerprintAndIdNot(
            Long ownerId, String serviceName, String usernameFingerprint, Long excludeId
    );
    long countByOwnerIdAndPasswordFingerprint(Long ownerId, String passwordFingerprint);
    long countByOwnerIdAndPasswordFingerprintAndIdNot(Long ownerId, String passwordFingerprint, Long excludeId);
}
