package com.lifeloop.repository;

import com.lifeloop.entity.HouseholdInvitation;
import com.lifeloop.enums.InvitationStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface HouseholdInvitationRepository extends JpaRepository<HouseholdInvitation, Long> {

    Optional<HouseholdInvitation> findByTokenHash(String tokenHash);

    Optional<HouseholdInvitation> findByIdAndHouseholdId(Long id, Long householdId);

    @Query("SELECT i FROM HouseholdInvitation i JOIN FETCH i.household JOIN FETCH i.invitedBy "
            + "WHERE LOWER(i.invitedEmail) = LOWER(:email) AND i.status = :status ORDER BY i.createdAt DESC")
    List<HouseholdInvitation> findByEmailAndStatus(@Param("email") String email, @Param("status") InvitationStatus status);

    @Query("SELECT i FROM HouseholdInvitation i JOIN FETCH i.invitedBy "
            + "WHERE i.household.id = :householdId ORDER BY i.createdAt DESC")
    List<HouseholdInvitation> findByHouseholdId(@Param("householdId") Long householdId);

    boolean existsByHouseholdIdAndInvitedEmailIgnoreCaseAndStatus(Long householdId, String email, InvitationStatus status);
}
