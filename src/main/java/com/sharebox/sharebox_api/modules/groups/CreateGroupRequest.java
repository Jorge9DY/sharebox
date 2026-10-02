package com.sharebox.sharebox_api.modules.groups;

import jakarta.validation.constraints.NotBlank;

public record CreateGroupRequest(@NotBlank String name) {
}
