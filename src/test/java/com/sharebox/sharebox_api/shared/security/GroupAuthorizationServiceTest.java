package com.sharebox.sharebox_api.shared.security;

import com.sharebox.sharebox_api.modules.groups.Group;
import com.sharebox.sharebox_api.modules.groups.GroupMember;
import com.sharebox.sharebox_api.modules.groups.GroupMemberRepository;
import com.sharebox.sharebox_api.modules.groups.GroupRole;
import com.sharebox.sharebox_api.modules.groups.MemberStatus;
import com.sharebox.sharebox_api.modules.users.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GroupAuthorizationServiceTest {

    @Mock
    private GroupMemberRepository groupMemberRepository;

    @InjectMocks
    private GroupAuthorizationService groupAuthorizationService;

    @Test
    void requireActiveMember_siEsMiembroActivo_noLanzaNada() {
        when(groupMemberRepository.existsByGroupIdAndUserIdAndStatus(1L, 2L, MemberStatus.ACTIVE)).thenReturn(true);

        assertThatCode(() -> groupAuthorizationService.requireActiveMember(1L, 2L)).doesNotThrowAnyException();
    }

    @Test
    void requireActiveMember_siNoEsMiembro_lanzaExcepcion() {
        when(groupMemberRepository.existsByGroupIdAndUserIdAndStatus(1L, 2L, MemberStatus.ACTIVE)).thenReturn(false);

        assertThatThrownBy(() -> groupAuthorizationService.requireActiveMember(1L, 2L))
                .isInstanceOf(NotGroupMemberException.class);
    }

    @Test
    void requireAdmin_siEsAdmin_noLanzaNada() {
        when(groupMemberRepository.findByGroupIdAndUserIdAndStatus(1L, 2L, MemberStatus.ACTIVE))
                .thenReturn(Optional.of(membershipWithRole(GroupRole.ADMIN)));

        assertThatCode(() -> groupAuthorizationService.requireAdmin(1L, 2L)).doesNotThrowAnyException();
    }

    @Test
    void requireAdmin_siEsMemberNoAdmin_lanzaInsufficientRole() {
        when(groupMemberRepository.findByGroupIdAndUserIdAndStatus(1L, 2L, MemberStatus.ACTIVE))
                .thenReturn(Optional.of(membershipWithRole(GroupRole.MEMBER)));

        assertThatThrownBy(() -> groupAuthorizationService.requireAdmin(1L, 2L))
                .isInstanceOf(InsufficientRoleException.class);
    }

    @Test
    void requireAdmin_siNoEsMiembro_lanzaNotGroupMember() {
        when(groupMemberRepository.findByGroupIdAndUserIdAndStatus(1L, 2L, MemberStatus.ACTIVE))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> groupAuthorizationService.requireAdmin(1L, 2L))
                .isInstanceOf(NotGroupMemberException.class);
    }

    private GroupMember membershipWithRole(GroupRole role) {
        User owner = new User("owner@example.com", "owner", "hashed");
        Group group = new Group("Grupo", owner);
        User member = new User("member@example.com", "member", "hashed");
        return new GroupMember(group, member, role);
    }
}
