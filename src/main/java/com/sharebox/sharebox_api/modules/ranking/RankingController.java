package com.sharebox.sharebox_api.modules.ranking;

import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Ranking")
@RestController
@RequestMapping("/api/groups/{groupId}/ranking")
public class RankingController {

    private final RankingService rankingService;

    public RankingController(RankingService rankingService) {
        this.rankingService = rankingService;
    }

    @Operation(summary = "Get a group's ranking",
            description = "Active members ordered by totalScore (sum of the stars received on their posts). "
                    + "position is global across pages.")
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "403", ref = "Forbidden")
    @GetMapping
    public PageResponse<RankingEntryDto> getRanking(@PathVariable Long groupId,
                                                      @AuthenticationPrincipal User currentUser,
                                                      @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return rankingService.getRanking(groupId, currentUser.getId(), pageable);
    }
}
