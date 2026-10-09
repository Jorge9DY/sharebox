package com.sharebox.sharebox_api.modules.users;

import com.sharebox.sharebox_api.shared.web.ResourceNotFoundException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Users")
@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserRepository userRepository;

    public UserController(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Operation(summary = "Get my profile")
    @GetMapping("/me")
    public UserSummaryDto me(@AuthenticationPrincipal User currentUser) {
        return toSummary(currentUser);
    }

    @Operation(summary = "Get a user's public profile")
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "404", ref = "NotFound")
    @GetMapping("/{id}")
    public UserSummaryDto getById(@PathVariable Long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("No existe ningún usuario con id " + id));
        return toSummary(user);
    }

    private UserSummaryDto toSummary(User user) {
        return new UserSummaryDto(user.getId(), user.getUsername());
    }
}
