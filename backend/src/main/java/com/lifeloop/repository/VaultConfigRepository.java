package com.lifeloop.repository;

import com.lifeloop.entity.VaultConfig;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VaultConfigRepository extends JpaRepository<VaultConfig, Long> {
    Optional<VaultConfig> findByUserId(Long userId);
    boolean existsByUserId(Long userId);
}
