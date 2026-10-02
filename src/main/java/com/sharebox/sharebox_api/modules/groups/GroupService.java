package com.sharebox.sharebox_api.modules.groups;

import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.shared.security.GroupAuthorizationService;
import com.sharebox.sharebox_api.shared.web.PageResponse;
import com.sharebox.sharebox_api.shared.web.ResourceNotFoundException;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GroupService {

    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final GroupAuthorizationService groupAuthorizationService;

    public GroupService(GroupRepository groupRepository, GroupMemberRepository groupMemberRepository,
                         GroupAuthorizationService groupAuthorizationService) {
        this.groupRepository = groupRepository;
        this.groupMemberRepository = groupMemberRepository;
        this.groupAuthorizationService = groupAuthorizationService;
    }

    @Transactional
    public GroupDto create(CreateGroupRequest request, User owner) {
        Group group = groupRepository.save(new Group(request.name(), owner));
        groupMemberRepository.save(new GroupMember(group, owner, GroupRole.ADMIN));
        return toDto(group);
    }

    public PageResponse<GroupDto> listForMember(Long userId, Pageable pageable) {
        return PageResponse.from(groupRepository.findGroupsForMember(userId, pageable));
    }

    public GroupDto getById(Long groupId, Long currentUserId) {
        groupAuthorizationService.requireActiveMember(groupId, currentUserId);
        return toDto(getGroupOrThrow(groupId));
    }

    @Transactional
    public GroupDto rename(Long groupId, UpdateGroupRequest request, Long currentUserId) {
        groupAuthorizationService.requireAdmin(groupId, currentUserId);
        Group group = getGroupOrThrow(groupId);
        group.rename(request.name());
        return toDto(group);
    }

    @Transactional
    public void delete(Long groupId, Long currentUserId) {
        groupAuthorizationService.requireAdmin(groupId, currentUserId);
        groupRepository.delete(getGroupOrThrow(groupId));
    }

    /**
     * Punto de acceso para otros módulos que necesiten el Group completo (p. ej. PostService al
     * crear un post): evita que esos módulos consulten GroupRepository directamente.
     */
    public Group getGroupOrThrow(Long groupId) {
        return groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("No existe ningún grupo con id " + groupId));
    }

    private GroupDto toDto(Group group) {
        return new GroupDto(group.getId(), group.getName(), group.getOwner().getId(), group.getCreatedAt());
    }
}
