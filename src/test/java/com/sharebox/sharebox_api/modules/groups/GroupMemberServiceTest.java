package com.sharebox.sharebox_api.modules.groups;

import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.modules.users.UserRepository;
import com.sharebox.sharebox_api.shared.security.GroupAuthorizationService;
import com.sharebox.sharebox_api.shared.web.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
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

    private Group groupWithId(long id) {
        User owner = new User("owner@example.com", "owner", "hashed");
        ReflectionTestUtils.setField(owner, "id", 1L);
        Group group = new Group("Cinefilos", owner);
        ReflectionTestUtils.setField(group, "id", id);
        return group;
    }

    @Test
    void invite_conEmailValidoYSinMembresiaPrevia_creaMiembro() {
        Group group = groupWithId(10L);
        User invited = new User("dani@example.com", "dani", "hashed");
        ReflectionTestUtils.setField(invited, "id", 2L);

        when(groupRepository.findById(10L)).thenReturn(Optional.of(group));
        when(userRepository.findByEmail("dani@example.com")).thenReturn(Optional.of(invited));
        when(groupMemberRepository.existsByGroupIdAndUserIdAndStatus(10L, 2L, MemberStatus.ACTIVE)).thenReturn(false);
        when(groupMemberRepository.save(any(GroupMember.class))).thenAnswer(invocation -> invocation.getArgument(0));

        GroupMemberDto dto = groupMemberService.invite(10L, new InviteMemberRequest("dani@example.com"), 1L);

        assertThat(dto.userId()).isEqualTo(2L);
        assertThat(dto.username()).isEqualTo("dani");
        assertThat(dto.role()).isEqualTo(GroupRole.MEMBER);
    }

    @Test
    void invite_conUsuarioYaMiembro_lanzaExcepcion() {
        Group group = groupWithId(10L);
        User invited = new User("dani@example.com", "dani", "hashed");
        ReflectionTestUtils.setField(invited, "id", 2L);

        when(groupRepository.findById(10L)).thenReturn(Optional.of(group));
        when(userRepository.findByEmail("dani@example.com")).thenReturn(Optional.of(invited));
        when(groupMemberRepository.existsByGroupIdAndUserIdAndStatus(10L, 2L, MemberStatus.ACTIVE)).thenReturn(true);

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
}
