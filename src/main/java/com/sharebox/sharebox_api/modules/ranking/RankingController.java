package com.sharebox.sharebox_api.modules.ranking;

import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.shared.web.PageResponse;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/groups/{groupId}/ranking")
public class RankingController {

    private final RankingService rankingService;

    public RankingController(RankingService rankingService) {
        this.rankingService = rankingService;
    }

    @GetMapping
    public PageResponse<RankingEntryDto> getRanking(@PathVariable Long groupId,
                                                      @AuthenticationPrincipal User currentUser,
                                                      @PageableDefault(size = 20) Pageable pageable) {
        return rankingService.getRanking(groupId, currentUser.getId(), pageable);
    }
}
