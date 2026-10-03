package com.sharebox.sharebox_api.modules.ranking;

import com.sharebox.sharebox_api.modules.users.UserSummaryDto;

public record RankingEntryDto(Integer position, UserSummaryDto user, Integer totalScore) {
}
