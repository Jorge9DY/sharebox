package com.sharebox.sharebox_api.modules.groups;

import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.modules.users.UserRepository;
import com.sharebox.sharebox_api.shared.security.GroupAuthorizationService;
import com.sharebox.sharebox_api.shared.web.PageResponse;
import com.sharebox.sharebox_api.shared.web.ResourceNotFoundException;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GroupMemberService {

    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final UserRepository userRepository;
    private final GroupAuthorizationService groupAuthorizationService;

    public GroupMemberService(GroupRepository groupRepository, GroupMemberRepository groupMemberRepository,
                               UserRepository userRepository, GroupAuthorizationService groupAuthorizationService) {
        this.groupRepository = groupRepository;
        this.groupMemberRepository = groupMemberRepository;
        this.userRepository = userRepository;
        this.groupAuthorizationService = groupAuthorizationService;
    }

    @Transactional
    public GroupMemberDto invite(Long groupId, InviteMemberRequest request, Long currentUserId) {
        groupAuthorizationService.requireAdmin(groupId, currentUserId);

        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("No existe ningún grupo con id " + groupId));

        User invitedUser = userRepository.findByEmail(request.email())
                .orElseThrow(() -> new ResourceNotFoundException("No existe ningún usuario con email " + request.email()));

        if (groupMemberRepository.existsByGroupIdAndUserIdAndStatus(groupId, invitedUser.getId(), MemberStatus.ACTIVE)) {
            throw new AlreadyGroupMemberException(request.email());
        }

        GroupMember membership = groupMemberRepository.save(new GroupMember(group, invitedUser, GroupRole.MEMBER));
        return toDto(membership);
    }

    public PageResponse<GroupMemberDto> listMembers(Long groupId, Long currentUserId, Pageable pageable) {
        groupAuthorizationService.requireActiveMember(groupId, currentUserId);
        return PageResponse.from(groupMemberRepository.findMembers(groupId, pageable));
    }

    /**
     * Punto de acceso para otros módulos que necesiten la membresía completa de un usuario
     * (p. ej. RatingService, para ajustar el total_score del autor de un post).
     */
    public GroupMember getActiveMembershipOrThrow(Long groupId, Long userId) {
        return groupMemberRepository.findByGroupIdAndUserIdAndStatus(groupId, userId, MemberStatus.ACTIVE)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "El usuario " + userId + " no es miembro activo del grupo " + groupId));
    }

    private GroupMemberDto toDto(GroupMember member) {
        return new GroupMemberDto(member.getUser().getId(), member.getUser().getUsername(), member.getRole(), member.getTotalScore());
    }
}
