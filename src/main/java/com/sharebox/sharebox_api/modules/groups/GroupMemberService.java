package com.sharebox.sharebox_api.modules.groups;

import com.sharebox.sharebox_api.modules.users.EmailAddresses;
import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.modules.users.UserRepository;
import com.sharebox.sharebox_api.shared.security.GroupAuthorizationService;
import com.sharebox.sharebox_api.shared.web.PageResponse;
import com.sharebox.sharebox_api.shared.web.ResourceNotFoundException;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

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

        User invitedUser = userRepository.findByEmail(EmailAddresses.normalize(request.email()))
                .orElseThrow(() -> new ResourceNotFoundException("No existe ningún usuario con email " + request.email()));

        Optional<GroupMember> existing = groupMemberRepository.findByGroupIdAndUserId(groupId, invitedUser.getId());
        if (existing.isPresent()) {
            GroupMember membership = existing.get();
            if (membership.getStatus() == MemberStatus.ACTIVE) {
                throw new AlreadyGroupMemberException(request.email());
            }
            // Fue expulsado antes: UNIQUE(group_id, user_id) impide una segunda fila, así que se reactiva la misma.
            membership.reactivate();
            return toDto(membership);
        }

        GroupMember membership = groupMemberRepository.save(new GroupMember(group, invitedUser, GroupRole.MEMBER));
        return toDto(membership);
    }

    @Transactional
    public GroupMemberDto updateRole(Long groupId, Long targetUserId, UpdateRoleRequest request, Long currentUserId) {
        lockGroup(groupId);
        groupAuthorizationService.requireAdmin(groupId, currentUserId);

        GroupMember target = getActiveMembershipOrThrow(groupId, targetUserId);
        if (target.getRole() == GroupRole.ADMIN && request.role() == GroupRole.MEMBER) {
            requireNotLastAdmin(groupId);
        }

        target.changeRole(request.role());
        return toDto(target);
    }

    /**
     * Soft delete: la fila pasa a REMOVED, pero sus posts, puntuaciones y total_score se conservan.
     */
    @Transactional
    public void removeMember(Long groupId, Long targetUserId, Long currentUserId) {
        lockGroup(groupId);
        groupAuthorizationService.requireAdmin(groupId, currentUserId);

        GroupMember target = getActiveMembershipOrThrow(groupId, targetUserId);
        if (target.getRole() == GroupRole.ADMIN) {
            requireNotLastAdmin(groupId);
        }

        target.markRemoved();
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

    /**
     * Igual que getActiveMembershipOrThrow pero sin filtrar por estado: un miembro expulsado conserva su
     * fila (y su total_score), y RatingService debe seguir manteniéndolo al día cuando puntúan sus posts.
     * Bloquea la fila hasta el final de la transacción: dos posts del mismo autor pueden recibir votos a la vez.
     */
    public GroupMember getMembershipForUpdateOrThrow(Long groupId, Long userId) {
        return groupMemberRepository.findByGroupIdAndUserIdForUpdate(groupId, userId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "El usuario " + userId + " no pertenece al grupo " + groupId));
    }

    /**
     * Debe ser lo PRIMERO que se ejecuta en updateRole/removeMember: toma SELECT ... FOR UPDATE sobre la fila
     * del grupo, así que dos cambios de rol/expulsiones simultáneos en el mismo grupo se ejecutan uno tras otro
     * y todo lo que se lea después (incluida la comprobación de admin) ya ve los cambios del anterior.
     * El resultado se descarta a propósito: si el grupo no existe, requireAdmin lanzará el mismo 403 de siempre
     * y no se revela qué ids de grupo existen.
     */
    private void lockGroup(Long groupId) {
        groupRepository.findByIdForUpdate(groupId);
    }

    private void requireNotLastAdmin(Long groupId) {
        long activeAdmins = groupMemberRepository.countByGroupIdAndRoleAndStatus(groupId, GroupRole.ADMIN, MemberStatus.ACTIVE);
        if (activeAdmins <= 1) {
            throw new LastAdminException();
        }
    }

    private GroupMemberDto toDto(GroupMember member) {
        return new GroupMemberDto(member.getUser().getId(), member.getUser().getUsername(), member.getRole(), member.getTotalScore());
    }
}
