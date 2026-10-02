package com.sharebox.sharebox_api.modules.groups;

import java.time.Instant;

public record GroupDto(Long id, String name, Long ownerId, Instant createdAt) {
}
