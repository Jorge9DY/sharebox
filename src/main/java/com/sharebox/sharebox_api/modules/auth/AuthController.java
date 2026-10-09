package com.sharebox.sharebox_api.modules.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    public AuthResponseDto register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    /**
     * getRemoteAddr() es la IP del cliente: con el perfil prod, Spring la toma de X-Forwarded-For
     * (forward-headers-strategy), porque delante de la app hay un proxy.
     */
    @PostMapping("/login")
    public AuthResponseDto login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        return authService.login(request, httpRequest.getRemoteAddr());
    }
}
