package com.sharebox.sharebox_api.modules.auth;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Auth", description = "Public endpoints that return the JWT used by every other endpoint.")
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @Operation(summary = "Register", description = "Creates the account and returns a JWT, so no separate login is needed.")
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "409", ref = "Conflict")
    @PostMapping("/register")
    public AuthResponseDto register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    /**
     * getRemoteAddr() es la IP del cliente: con el perfil prod, Spring la toma de X-Forwarded-For
     * (forward-headers-strategy), porque delante de la app hay un proxy.
     */
    @Operation(summary = "Log in",
            description = "Returns a JWT. After 5 failed attempts for an email (or 20 from an IP) within 15 minutes, "
                    + "further attempts get 429 with a Retry-After header, even with the right password.")
    @ApiResponse(responseCode = "200", description = "OK")
    @ApiResponse(responseCode = "401", description = "Wrong email or password (INVALID_CREDENTIALS).",
            ref = "Unauthorized")
    @ApiResponse(responseCode = "429", ref = "TooManyRequests")
    @PostMapping("/login")
    public AuthResponseDto login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        return authService.login(request, httpRequest.getRemoteAddr());
    }
}
