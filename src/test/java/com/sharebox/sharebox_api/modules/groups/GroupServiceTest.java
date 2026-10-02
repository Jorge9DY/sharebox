package com.sharebox.sharebox_api.modules.groups;

import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.shared.security.GroupAuthorizationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GroupServiceTest {

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private GroupMemberRepository groupMemberRepository;

    @Mock
    private GroupAuthorizationService groupAuthorizationService;

    @InjectMocks
    private GroupService groupService;

    @Test
    void create_dejaAlCreadorComoAdminDelGrupo() {
        User owner = new User("carla@example.com", "carla", "hashed");
        ReflectionTestUtils.setField(owner, "id", 1L);

        when(groupRepository.save(any(Group.class))).thenAnswer(invocation -> {
            Group group = invocation.getArgument(0);
            ReflectionTestUtils.setField(group, "id", 10L);
            return group;
        });

        GroupDto dto = groupService.create(new CreateGroupRequest("Cinefilos"), owner);

        assertThat(dto.id()).isEqualTo(10L);
        assertThat(dto.ownerId()).isEqualTo(1L);

        ArgumentCaptor<GroupMember> memberCaptor = ArgumentCaptor.forClass(GroupMember.class);
        verify(groupMemberRepository).save(memberCaptor.capture());
        assertThat(memberCaptor.getValue().getRole()).isEqualTo(GroupRole.ADMIN);
        assertThat(memberCaptor.getValue().getUser()).isEqualTo(owner);
    }
}
