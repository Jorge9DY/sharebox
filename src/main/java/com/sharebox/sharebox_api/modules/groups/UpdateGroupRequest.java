package com.sharebox.sharebox_api.modules.groups;

import jakarta.validation.constraints.NotBlank;

public record UpdateGroupRequest(@NotBlank String name) {
}
