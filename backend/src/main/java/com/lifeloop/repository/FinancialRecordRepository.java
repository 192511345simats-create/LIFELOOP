package com.lifeloop.repository;

import com.lifeloop.entity.FinancialRecord;
import com.lifeloop.enums.FinancialRecordType;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FinancialRecordRepository extends JpaRepository<FinancialRecord, Long> {

    @Query("SELECT r FROM FinancialRecord r LEFT JOIN FETCH r.category WHERE r.owner.id = :ownerId AND r.deleted = false ORDER BY r.transactionDate DESC, r.id DESC")
    List<FinancialRecord> findAllActiveByOwnerId(@Param("ownerId") Long ownerId);

    @Query("SELECT r FROM FinancialRecord r LEFT JOIN FETCH r.category WHERE r.id = :id AND r.owner.id = :ownerId AND r.deleted = false")
    Optional<FinancialRecord> findActiveByIdAndOwnerId(@Param("id") Long id, @Param("ownerId") Long ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM FinancialRecord r WHERE r.id = :id AND r.owner.id = :ownerId AND r.deleted = false")
    Optional<FinancialRecord> findActiveByIdAndOwnerIdForUpdate(@Param("id") Long id, @Param("ownerId") Long ownerId);

    List<FinancialRecord> findByOwnerIdAndRecordTypeAndDeletedFalseOrderByTransactionDateAsc(
            Long ownerId, FinancialRecordType recordType
    );
}
