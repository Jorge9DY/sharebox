package com.sharebox.sharebox_api.modules.groups;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GroupRepository extends JpaRepository<Group, Long> {

    @Query("""
            SELECT new com.sharebox.sharebox_api.modules.groups.GroupDto(g.id, g.name, g.owner.id, g.createdAt)
            FROM GroupMember gm
            JOIN gm.group g
            WHERE gm.user.id = :userId AND gm.status = com.sharebox.sharebox_api.modules.groups.MemberStatus.ACTIVE
            ORDER BY g.createdAt DESC
            """)
    Page<GroupDto> findGroupsForMember(@Param("userId") Long userId, Pageable pageable);
}
