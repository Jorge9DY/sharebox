package com.sharebox.sharebox_api.modules.auth;

import com.sharebox.sharebox_api.modules.users.User;
import com.sharebox.sharebox_api.modules.users.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtService jwtService;

    @Mock
    private LoginAttemptLimiter loginAttemptLimiter;

    private static final String IP = "203.0.113.7";

    @InjectMocks
    private AuthService authService;

    @Test
    void register_conEmailYUsernameLibres_creaUsuarioYDevuelveToken() {
        RegisterRequest request = new RegisterRequest("ana@example.com", "ana", "password123");
        when(userRepository.existsByEmail(request.email())).thenReturn(false);
        when(userRepository.existsByUsername(request.username())).thenReturn(false);
        when(passwordEncoder.encode(request.password())).thenReturn("hashed");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            ReflectionTestUtils.setField(user, "id", 1L);
            return user;
        });
        when(jwtService.generateToken(1L)).thenReturn("token-123");

        AuthResponseDto response = authService.register(request);

        assertThat(response.token()).isEqualTo("token-123");
    }

    @Test
    void register_conEmailYaRegistrado_lanzaExcepcion() {
        RegisterRequest request = new RegisterRequest("ana@example.com", "ana", "password123");
        when(userRepository.existsByEmail(request.email())).thenReturn(true);

        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOf(EmailAlreadyInUseException.class);
    }

    @Test
    void register_conUsernameYaEnUso_lanzaExcepcion() {
        RegisterRequest request = new RegisterRequest("nueva@example.com", "ana", "password123");
        when(userRepository.existsByEmail(request.email())).thenReturn(false);
        when(userRepository.existsByUsername(request.username())).thenReturn(true);

        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOf(UsernameAlreadyInUseException.class);
    }

    @Test
    void login_conCredencialesCorrectas_devuelveToken() {
        User user = new User("ana@example.com", "ana", "hashed");
        ReflectionTestUtils.setField(user, "id", 1L);

        LoginRequest request = new LoginRequest("ana@example.com", "password123");
        when(userRepository.findByEmail(request.email())).thenReturn(Optional.of(user));
        when(passwordEncoder.matches(request.password(), user.getPasswordHash())).thenReturn(true);
        when(jwtService.generateToken(1L)).thenReturn("token-123");

        AuthResponseDto response = authService.login(request, IP);

        assertThat(response.token()).isEqualTo("token-123");
        verify(loginAttemptLimiter).acquire("ana@example.com", IP);
        verify(loginAttemptLimiter).onSuccess("ana@example.com", IP); // devuelve la reserva
    }

    @Test
    void login_conLimiteAgotado_lanza429SinBuscarUsuarioNiComprobarPassword() {
        LoginRequest request = new LoginRequest("ana@example.com", "password123");
        doThrow(new TooManyLoginAttemptsException(600)).when(loginAttemptLimiter).acquire("ana@example.com", IP);

        assertThatThrownBy(() -> authService.login(request, IP))
                .isInstanceOf(TooManyLoginAttemptsException.class);

        // Ni siquiera se mira si la contraseña es correcta: la respuesta no puede delatar un acierto.
        verify(userRepository, never()).findByEmail(any());
        verify(passwordEncoder, never()).matches(any(), any());
    }

    @Test
    void login_conEmailInexistente_lanzaExcepcion() {
        LoginRequest request = new LoginRequest("no-existe@example.com", "password123");
        when(userRepository.findByEmail(request.email())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.login(request, IP))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void login_conPasswordIncorrecta_lanzaExcepcion() {
        User user = new User("ana@example.com", "ana", "hashed");
        ReflectionTestUtils.setField(user, "id", 1L);

        LoginRequest request = new LoginRequest("ana@example.com", "incorrecta");
        when(userRepository.findByEmail(request.email())).thenReturn(Optional.of(user));
        when(passwordEncoder.matches(request.password(), user.getPasswordHash())).thenReturn(false);

        assertThatThrownBy(() -> authService.login(request, IP))
                .isInstanceOf(InvalidCredentialsException.class);

        verify(loginAttemptLimiter, never()).onSuccess(any(), any()); // el fallo se queda contado
    }
}
