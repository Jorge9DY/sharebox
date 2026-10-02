package com.sharebox.sharebox_api.modules.groups;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface GroupMemberRepository extends JpaRepository<GroupMember, Long> {

    boolean existsByGroupIdAndUserIdAndStatus(Long groupId, Long userId, MemberStatus status);

    Optional<GroupMember> findByGroupIdAndUserIdAndStatus(Long groupId, Long userId, MemberStatus status);

    @Query("""
            SELECT new com.sharebox.sharebox_api.modules.groups.GroupMemberDto(m.user.id, m.user.username, m.role, m.totalScore)
            FROM GroupMember m
            WHERE m.group.id = :groupId AND m.status = com.sharebox.sharebox_api.modules.groups.MemberStatus.ACTIVE
            ORDER BY m.joinedAt ASC
            """)
    Page<GroupMemberDto> findMembers(@Param("groupId") Long groupId, Pageable pageable);
}
