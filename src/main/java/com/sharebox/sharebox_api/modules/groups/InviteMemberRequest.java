package com.sharebox.sharebox_api.modules.groups;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record InviteMemberRequest(@NotBlank @Email String email) {
}
