package com.sharebox.sharebox_api.modules.groups;

import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.modules.users.UserRepository;
import com.sharebox.sharebox_api.shared.security.GroupAuthorizationService;
import com.sharebox.sharebox_api.shared.security.InsufficientRoleException;
import com.sharebox.sharebox_api.shared.web.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GroupMemberServiceTest {

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private GroupMemberRepository groupMemberRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private GroupAuthorizationService groupAuthorizationService;

    @InjectMocks
    private GroupMemberService groupMemberService;

    private User userWithId(long id, String username) {
        User user = new User(username + "@example.com", username, "hashed");
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }

    private Group groupWithId(long id) {
        Group group = new Group("Cinefilos", userWithId(1L, "owner"));
        ReflectionTestUtils.setField(group, "id", id);
        return group;
    }

    private GroupMember membership(long userId, String username, GroupRole role) {
        return new GroupMember(groupWithId(10L), userWithId(userId, username), role);
    }

    // ---------- invite ----------

    @Test
    void invite_conEmailValidoYSinMembresiaPrevia_creaMiembro() {
        Group group = groupWithId(10L);
        User invited = userWithId(2L, "dani");

        when(groupRepository.findById(10L)).thenReturn(Optional.of(group));
        when(userRepository.findByEmail("dani@example.com")).thenReturn(Optional.of(invited));
        when(groupMemberRepository.findByGroupIdAndUserId(10L, 2L)).thenReturn(Optional.empty());
        when(groupMemberRepository.save(any(GroupMember.class))).thenAnswer(invocation -> invocation.getArgument(0));

        GroupMemberDto dto = groupMemberService.invite(10L, new InviteMemberRequest("dani@example.com"), 1L);

        assertThat(dto.userId()).isEqualTo(2L);
        assertThat(dto.username()).isEqualTo("dani");
        assertThat(dto.role()).isEqualTo(GroupRole.MEMBER);
    }

    @Test
    void invite_conUsuarioYaMiembroActivo_lanzaExcepcion() {
        Group group = groupWithId(10L);
        User invited = userWithId(2L, "dani");

        when(groupRepository.findById(10L)).thenReturn(Optional.of(group));
        when(userRepository.findByEmail("dani@example.com")).thenReturn(Optional.of(invited));
        when(groupMemberRepository.findByGroupIdAndUserId(10L, 2L))
                .thenReturn(Optional.of(membership(2L, "dani", GroupRole.MEMBER)));

        assertThatThrownBy(() -> groupMemberService.invite(10L, new InviteMemberRequest("dani@example.com"), 1L))
                .isInstanceOf(AlreadyGroupMemberException.class);
    }

    @Test
    void invite_conEmailQueNoCorrespondeAUsuarioRegistrado_lanzaExcepcion() {
        Group group = groupWithId(10L);

        when(groupRepository.findById(10L)).thenReturn(Optional.of(group));
        when(userRepository.findByEmail("noexiste@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> groupMemberService.invite(10L, new InviteMemberRequest("noexiste@example.com"), 1L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void invite_aUnExpulsado_reactivaLaMismaFilaConservandoSuScore() {
        Group group = groupWithId(10L);
        User invited = userWithId(2L, "dani");
        GroupMember expelled = membership(2L, "dani", GroupRole.ADMIN);
        expelled.addToScore(12);
        expelled.markRemoved();

        when(groupRepository.findById(10L)).thenReturn(Optional.of(group));
        when(userRepository.findByEmail("dani@example.com")).thenReturn(Optional.of(invited));
        when(groupMemberRepository.findByGroupIdAndUserId(10L, 2L)).thenReturn(Optional.of(expelled));

        GroupMemberDto dto = groupMemberService.invite(10L, new InviteMemberRequest("dani@example.com"), 1L);

        assertThat(expelled.getStatus()).isEqualTo(MemberStatus.ACTIVE);
        assertThat(dto.role()).isEqualTo(GroupRole.MEMBER); // vuelve como MEMBER aunque fuera ADMIN
        assertThat(dto.totalScore()).isEqualTo(12);
        verify(groupMemberRepository, never()).save(any());
    }

    // ---------- updateRole ----------

    @Test
    void updateRole_promocionarAUnMember_loConvierteEnAdmin() {
        GroupMember target = membership(2L, "dani", GroupRole.MEMBER);
        when(groupMemberRepository.findByGroupIdAndUserIdAndStatus(10L, 2L, MemberStatus.ACTIVE))
                .thenReturn(Optional.of(target));

        GroupMemberDto dto = groupMemberService.updateRole(10L, 2L, new UpdateRoleRequest(GroupRole.ADMIN), 1L);

        assertThat(dto.role()).isEqualTo(GroupRole.ADMIN);
        verify(groupMemberRepository, never()).countByGroupIdAndRoleAndStatus(any(), any(), any());
    }

    @Test
    void updateRole_degradarAUnAdminHabiendoOtroAdmin_lo_permite() {
        GroupMember target = membership(2L, "dani", GroupRole.ADMIN);
        when(groupMemberRepository.findByGroupIdAndUserIdAndStatus(10L, 2L, MemberStatus.ACTIVE))
                .thenReturn(Optional.of(target));
        when(groupMemberRepository.countByGroupIdAndRoleAndStatus(10L, GroupRole.ADMIN, MemberStatus.ACTIVE)).thenReturn(2L);

        GroupMemberDto dto = groupMemberService.updateRole(10L, 2L, new UpdateRoleRequest(GroupRole.MEMBER), 1L);

        assertThat(dto.role()).isEqualTo(GroupRole.MEMBER);
    }

    @Test
    void updateRole_degradarAlUltimoAdmin_lanzaLastAdminYNoCambiaNada() {
        GroupMember target = membership(1L, "carla", GroupRole.ADMIN);
        when(groupMemberRepository.findByGroupIdAndUserIdAndStatus(10L, 1L, MemberStatus.ACTIVE))
                .thenReturn(Optional.of(target));
        when(groupMemberRepository.countByGroupIdAndRoleAndStatus(10L, GroupRole.ADMIN, MemberStatus.ACTIVE)).thenReturn(1L);

        assertThatThrownBy(() -> groupMemberService.updateRole(10L, 1L, new UpdateRoleRequest(GroupRole.MEMBER), 1L))
                .isInstanceOf(LastAdminException.class);

        assertThat(target.getRole()).isEqualTo(GroupRole.ADMIN);
    }

    @Test
    void updateRole_sobreUnUsuarioQueNoEsMiembroActivo_lanzaNotFound() {
        when(groupMemberRepository.findByGroupIdAndUserIdAndStatus(10L, 99L, MemberStatus.ACTIVE))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> groupMemberService.updateRole(10L, 99L, new UpdateRoleRequest(GroupRole.ADMIN), 1L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void updateRole_siQuienLoPideNoEsAdmin_noTocaNada() {
        doThrow(new InsufficientRoleException("no eres admin")).when(groupAuthorizationService).requireAdmin(10L, 3L);

        assertThatThrownBy(() -> groupMemberService.updateRole(10L, 2L, new UpdateRoleRequest(GroupRole.ADMIN), 3L))
                .isInstanceOf(InsufficientRoleException.class);

        verify(groupMemberRepository, never()).findByGroupIdAndUserIdAndStatus(any(), any(), any());
    }

    @Test
    void updateRole_bloqueaLaFilaDelGrupoANTESDeComprobarPermisos() {
        GroupMember target = membership(2L, "dani", GroupRole.MEMBER);
        when(groupMemberRepository.findByGroupIdAndUserIdAndStatus(10L, 2L, MemberStatus.ACTIVE))
                .thenReturn(Optional.of(target));

        groupMemberService.updateRole(10L, 2L, new UpdateRoleRequest(GroupRole.ADMIN), 1L);

        InOrder order = inOrder(groupRepository, groupAuthorizationService);
        order.verify(groupRepository).findByIdForUpdate(10L);
        order.verify(groupAuthorizationService).requireAdmin(10L, 1L);
    }

    // ---------- removeMember ----------

    @Test
    void removeMember_aUnMember_hacerSoftDelete() {
        GroupMember target = membership(2L, "dani", GroupRole.MEMBER);
        target.addToScore(7);
        when(groupMemberRepository.findByGroupIdAndUserIdAndStatus(10L, 2L, MemberStatus.ACTIVE))
                .thenReturn(Optional.of(target));

        groupMemberService.removeMember(10L, 2L, 1L);

        assertThat(target.getStatus()).isEqualTo(MemberStatus.REMOVED);
        assertThat(target.getTotalScore()).isEqualTo(7); // el score se conserva
        verify(groupMemberRepository, never()).delete(any());
        verify(groupMemberRepository, never()).countByGroupIdAndRoleAndStatus(any(), any(), any());
    }

    @Test
    void removeMember_aUnAdminHabiendoOtroAdmin_lo_permite() {
        GroupMember target = membership(2L, "dani", GroupRole.ADMIN);
        when(groupMemberRepository.findByGroupIdAndUserIdAndStatus(10L, 2L, MemberStatus.ACTIVE))
                .thenReturn(Optional.of(target));
        when(groupMemberRepository.countByGroupIdAndRoleAndStatus(10L, GroupRole.ADMIN, MemberStatus.ACTIVE)).thenReturn(2L);

        groupMemberService.removeMember(10L, 2L, 1L);

        assertThat(target.getStatus()).isEqualTo(MemberStatus.REMOVED);
    }

    @Test
    void removeMember_alUltimoAdmin_lanzaLastAdminYNoLoExpulsa() {
        GroupMember target = membership(1L, "carla", GroupRole.ADMIN);
        when(groupMemberRepository.findByGroupIdAndUserIdAndStatus(10L, 1L, MemberStatus.ACTIVE))
                .thenReturn(Optional.of(target));
        when(groupMemberRepository.countByGroupIdAndRoleAndStatus(10L, GroupRole.ADMIN, MemberStatus.ACTIVE)).thenReturn(1L);

        assertThatThrownBy(() -> groupMemberService.removeMember(10L, 1L, 1L))
                .isInstanceOf(LastAdminException.class);

        assertThat(target.getStatus()).isEqualTo(MemberStatus.ACTIVE);
    }

    @Test
    void removeMember_siQuienLoPideNoEsAdmin_noTocaNada() {
        doThrow(new InsufficientRoleException("no eres admin")).when(groupAuthorizationService).requireAdmin(10L, 3L);

        assertThatThrownBy(() -> groupMemberService.removeMember(10L, 2L, 3L))
                .isInstanceOf(InsufficientRoleException.class);

        verify(groupMemberRepository, never()).findByGroupIdAndUserIdAndStatus(any(), any(), any());
    }

    @Test
    void removeMember_sobreUnUsuarioQueNoEsMiembroActivo_lanzaNotFound() {
        when(groupMemberRepository.findByGroupIdAndUserIdAndStatus(10L, 99L, MemberStatus.ACTIVE))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> groupMemberService.removeMember(10L, 99L, 1L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void removeMember_bloqueaLaFilaDelGrupoANTESDeComprobarPermisos() {
        GroupMember target = membership(2L, "dani", GroupRole.MEMBER);
        when(groupMemberRepository.findByGroupIdAndUserIdAndStatus(10L, 2L, MemberStatus.ACTIVE))
                .thenReturn(Optional.of(target));

        groupMemberService.removeMember(10L, 2L, 1L);

        InOrder order = inOrder(groupRepository, groupAuthorizationService);
        order.verify(groupRepository).findByIdForUpdate(10L);
        order.verify(groupAuthorizationService).requireAdmin(10L, 1L);
    }

    // ---------- getMembershipForUpdateOrThrow ----------

    @Test
    void getMembershipForUpdateOrThrow_devuelveLaFilaAunqueEstéExpulsado() {
        GroupMember expelled = membership(2L, "dani", GroupRole.MEMBER);
        expelled.markRemoved();
        when(groupMemberRepository.findByGroupIdAndUserIdForUpdate(10L, 2L)).thenReturn(Optional.of(expelled));

        assertThat(groupMemberService.getMembershipForUpdateOrThrow(10L, 2L)).isSameAs(expelled);
    }
}
