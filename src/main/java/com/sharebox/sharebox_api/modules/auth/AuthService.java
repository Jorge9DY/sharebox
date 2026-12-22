package com.sharebox.sharebox_api.modules.auth;

import com.sharebox.sharebox_api.modules.users.EmailAddresses;
import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.modules.users.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final LoginAttemptLimiter loginAttemptLimiter;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService,
                       LoginAttemptLimiter loginAttemptLimiter) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.loginAttemptLimiter = loginAttemptLimiter;
    }

    public AuthResponseDto register(RegisterRequest request) {
        String email = EmailAddresses.normalize(request.email());
        if (userRepository.existsByEmail(email)) {
            throw new EmailAlreadyInUseException(request.email());
        }
        if (userRepository.existsByUsername(request.username())) {
            throw new UsernameAlreadyInUseException(request.username());
        }

        User user = new User(email, request.username(), passwordEncoder.encode(request.password()));
        user = userRepository.save(user);

        return new AuthResponseDto(jwtService.generateToken(user.getId()));
    }

    public AuthResponseDto login(LoginRequest request, String clientIp) {
        // Primero el límite: si está agotado se responde 429 SIN mirar la contraseña, aunque fuera correcta;
        // si no, un atacante distinguiría por la respuesta cuándo ha acertado.
        loginAttemptLimiter.acquire(request.email(), clientIp);

        User user = userRepository.findByEmail(EmailAddresses.normalize(request.email()))
                .orElseThrow(InvalidCredentialsException::new);

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }

        loginAttemptLimiter.onSuccess(request.email(), clientIp);
        return new AuthResponseDto(jwtService.generateToken(user.getId()));
    }
}
