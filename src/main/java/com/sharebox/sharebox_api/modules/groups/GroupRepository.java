package com.sharebox.sharebox_api.modules.groups;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface GroupRepository extends JpaRepository<Group, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT g FROM Group g WHERE g.id = :id")
    Optional<Group> findByIdForUpdate(@Param("id") Long id);

    @Query("""
            SELECT new com.sharebox.sharebox_api.modules.groups.GroupDto(g.id, g.name, g.owner.id, g.createdAt)
            FROM GroupMember gm
            JOIN gm.group g
            WHERE gm.user.id = :userId AND gm.status = com.sharebox.sharebox_api.modules.groups.MemberStatus.ACTIVE
            ORDER BY g.createdAt DESC
            """)
    Page<GroupDto> findGroupsForMember(@Param("userId") Long userId, Pageable pageable);
}
