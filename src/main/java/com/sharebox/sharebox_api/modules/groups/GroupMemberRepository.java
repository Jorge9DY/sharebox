package com.sharebox.sharebox_api.modules.groups;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface GroupMemberRepository extends JpaRepository<GroupMember, Long> {

    boolean existsByGroupIdAndUserIdAndStatus(Long groupId, Long userId, MemberStatus status);

    Optional<GroupMember> findByGroupIdAndUserIdAndStatus(Long groupId, Long userId, MemberStatus status);

    Optional<GroupMember> findByGroupIdAndUserId(Long groupId, Long userId);

    /** SELECT ... FOR UPDATE: para modificar total_score sin perder cambios simultáneos. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM GroupMember m WHERE m.group.id = :groupId AND m.user.id = :userId")
    Optional<GroupMember> findByGroupIdAndUserIdForUpdate(@Param("groupId") Long groupId, @Param("userId") Long userId);

    long countByGroupIdAndRoleAndStatus(Long groupId, GroupRole role, MemberStatus status);

    @Query("""
            SELECT new com.sharebox.sharebox_api.modules.groups.GroupMemberDto(m.user.id, m.user.username, m.role, m.totalScore)
            FROM GroupMember m
            WHERE m.group.id = :groupId AND m.status = com.sharebox.sharebox_api.modules.groups.MemberStatus.ACTIVE
            ORDER BY m.joinedAt ASC
            """)
    Page<GroupMemberDto> findMembers(@Param("groupId") Long groupId, Pageable pageable);

    @Query("""
            SELECT m FROM GroupMember m
            JOIN FETCH m.user
            WHERE m.group.id = :groupId AND m.status = :status
            ORDER BY m.totalScore DESC, m.id ASC
            """)
    Page<GroupMember> findByGroupIdAndStatusOrderByTotalScoreDesc(
            @Param("groupId") Long groupId, @Param("status") MemberStatus status, Pageable pageable);
}
