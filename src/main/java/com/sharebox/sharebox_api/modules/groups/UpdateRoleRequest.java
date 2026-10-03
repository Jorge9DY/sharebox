package com.sharebox.sharebox_api.modules.groups;

import jakarta.validation.constraints.NotNull;

public record UpdateRoleRequest(@NotNull GroupRole role) {
}
