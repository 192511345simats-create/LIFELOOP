package com.lifeloop.repository;

import com.lifeloop.entity.Repayment;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RepaymentRepository extends JpaRepository<Repayment, Long> {
    List<Repayment> findByFinancialRecordIdAndOwnerIdOrderByRepaymentDateAscIdAsc(Long financialRecordId, Long ownerId);
    boolean existsByFinancialRecordIdAndIdempotencyKey(Long financialRecordId, String idempotencyKey);
}
