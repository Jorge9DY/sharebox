package com.sharebox.sharebox_api.modules.ranking;

import com.sharebox.sharebox_api.modules.groups.Group;
import com.sharebox.sharebox_api.modules.groups.GroupMember;
import com.sharebox.sharebox_api.modules.groups.GroupMemberRepository;
import com.sharebox.sharebox_api.modules.groups.GroupRole;
import com.sharebox.sharebox_api.modules.groups.MemberStatus;
import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.shared.security.GroupAuthorizationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RankingServiceTest {

    @Mock
    private GroupMemberRepository groupMemberRepository;

    @Mock
    private GroupAuthorizationService groupAuthorizationService;

    @InjectMocks
    private RankingService rankingService;

    private GroupMember memberWithScore(long userId, String username, int totalScore) {
        User user = new User(username + "@example.com", username, "hashed");
        ReflectionTestUtils.setField(user, "id", userId);
        User owner = new User("owner@example.com", "owner", "hashed");
        Group group = new Group("Cinefilos", owner);
        ReflectionTestUtils.setField(group, "id", 10L);
        GroupMember member = new GroupMember(group, user, GroupRole.MEMBER);
        member.addToScore(totalScore);
        return member;
    }

    @Test
    void getRanking_enLaPrimeraPagina_lasPosicionesEmpiezanEn1() {
        Pageable pageable = PageRequest.of(0, 2);
        Page<GroupMember> page = new PageImpl<>(
                List.of(memberWithScore(1L, "ana", 20), memberWithScore(2L, "bea", 15)),
                pageable, 5);

        when(groupMemberRepository.findByGroupIdAndStatusOrderByTotalScoreDesc(10L, MemberStatus.ACTIVE, pageable))
                .thenReturn(page);

        var response = rankingService.getRanking(10L, 99L, pageable);

        assertThat(response.content()).extracting("position").containsExactly(1, 2);
        assertThat(response.content()).extracting("totalScore").containsExactly(20, 15);
        assertThat(response.totalElements()).isEqualTo(5);
        verify(groupAuthorizationService).requireActiveMember(10L, 99L);
    }

    @Test
    void getRanking_enLaSegundaPagina_lasPosicionesContinuanDesdeElOffset() {
        Pageable pageable = PageRequest.of(1, 2); // offset = 2
        Page<GroupMember> page = new PageImpl<>(
                List.of(memberWithScore(3L, "carla", 10), memberWithScore(4L, "dani", 5)),
                pageable, 5);

        when(groupMemberRepository.findByGroupIdAndStatusOrderByTotalScoreDesc(10L, MemberStatus.ACTIVE, pageable))
                .thenReturn(page);

        var response = rankingService.getRanking(10L, 99L, pageable);

        assertThat(response.content()).extracting("position").containsExactly(3, 4);
    }
}
