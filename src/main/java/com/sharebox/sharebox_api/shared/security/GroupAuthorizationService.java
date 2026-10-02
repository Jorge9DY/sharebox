package com.sharebox.sharebox_api.shared.security;

import com.sharebox.sharebox_api.modules.groups.GroupMember;
import com.sharebox.sharebox_api.modules.groups.GroupMemberRepository;
import com.sharebox.sharebox_api.modules.groups.GroupRole;
import com.sharebox.sharebox_api.modules.groups.MemberStatus;
import org.springframework.stereotype.Service;

@Service
public class GroupAuthorizationService {

    private final GroupMemberRepository groupMemberRepository;

    public GroupAuthorizationService(GroupMemberRepository groupMemberRepository) {
        this.groupMemberRepository = groupMemberRepository;
    }

    public void requireActiveMember(Long groupId, Long userId) {
        boolean isActiveMember = groupMemberRepository.existsByGroupIdAndUserIdAndStatus(groupId, userId, MemberStatus.ACTIVE);
        if (!isActiveMember) {
            throw new NotGroupMemberException("El usuario " + userId + " no es miembro activo del grupo " + groupId);
        }
    }

    public void requireAdmin(Long groupId, Long userId) {
        GroupMember membership = groupMemberRepository.findByGroupIdAndUserIdAndStatus(groupId, userId, MemberStatus.ACTIVE)
                .orElseThrow(() -> new NotGroupMemberException("El usuario " + userId + " no es miembro activo del grupo " + groupId));

        if (membership.getRole() != GroupRole.ADMIN) {
            throw new InsufficientRoleException("El usuario " + userId + " no es administrador del grupo " + groupId);
        }
    }
}
