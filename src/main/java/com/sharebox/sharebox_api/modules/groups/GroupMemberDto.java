package com.sharebox.sharebox_api.modules.groups;

public record GroupMemberDto(Long userId, String username, GroupRole role, Integer totalScore) {
}
