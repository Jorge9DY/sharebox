package com.sharebox.sharebox_api.modules.ranking;

import com.sharebox.sharebox_api.modules.groups.GroupMember;
import com.sharebox.sharebox_api.modules.groups.GroupMemberRepository;
import com.sharebox.sharebox_api.modules.groups.MemberStatus;
import com.sharebox.sharebox_api.modules.users.UserSummaryDto;
import com.sharebox.sharebox_api.shared.security.GroupAuthorizationService;
import com.sharebox.sharebox_api.shared.web.PageResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.IntStream;

@Service
public class RankingService {

    private final GroupMemberRepository groupMemberRepository;
    private final GroupAuthorizationService groupAuthorizationService;

    public RankingService(GroupMemberRepository groupMemberRepository, GroupAuthorizationService groupAuthorizationService) {
        this.groupMemberRepository = groupMemberRepository;
        this.groupAuthorizationService = groupAuthorizationService;
    }

    public PageResponse<RankingEntryDto> getRanking(Long groupId, Long currentUserId, Pageable pageable) {
        groupAuthorizationService.requireActiveMember(groupId, currentUserId);

        Page<GroupMember> page = groupMemberRepository.findByGroupIdAndStatusOrderByTotalScoreDesc(
                groupId, MemberStatus.ACTIVE, pageable);

        List<GroupMember> members = page.getContent();
        long offset = pageable.getOffset();

        List<RankingEntryDto> content = IntStream.range(0, members.size())
                .mapToObj(i -> toDto(members.get(i), (int) (offset + i + 1)))
                .toList();

        return new PageResponse<>(content, page.getNumber(), page.getSize(), page.getTotalElements());
    }

    private RankingEntryDto toDto(GroupMember member, int position) {
        UserSummaryDto user = new UserSummaryDto(member.getUser().getId(), member.getUser().getUsername());
        return new RankingEntryDto(position, user, member.getTotalScore());
    }
}
