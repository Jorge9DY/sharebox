package com.sharebox.sharebox_api.modules.auth;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Límite de intentos de login fallidos, por email y por IP, en memoria (una sola instancia de la app).
 * <p>
 * Cada clave tiene una ventana que empieza con su primer intento y dura {@code window}. Para que el límite
 * aguante peticiones simultáneas, el intento se RESERVA sumándolo de forma atómica antes de comprobar la
 * contraseña ({@link #acquire}); si el login acierta, {@link #onSuccess} devuelve esa reserva. El efecto
 * neto es que solo cuentan los fallos, sin la carrera de "comprobar el contador y sumar después".
 */
@Component
public class LoginAttemptLimiter {

    private record Window(Instant start, int attempts) {
    }

    private final Map<String, Window> byEmail = new ConcurrentHashMap<>();
    private final Map<String, Window> byIp = new ConcurrentHashMap<>();

    private final int maxPerEmail;
    private final int maxPerIp;
    private final Duration window;
    private final Clock clock;

    @Autowired
    public LoginAttemptLimiter(@Value("${app.login-limit.max-failures-per-email}") int maxPerEmail,
                               @Value("${app.login-limit.max-failures-per-ip}") int maxPerIp,
                               @Value("${app.login-limit.window}") Duration window) {
        this(maxPerEmail, maxPerIp, window, Clock.systemUTC());
    }

    /** Para los tests: un reloj controlable evita esperar minutos reales. */
    LoginAttemptLimiter(int maxPerEmail, int maxPerIp, Duration window, Clock clock) {
        this.maxPerEmail = maxPerEmail;
        this.maxPerIp = maxPerIp;
        this.window = window;
        this.clock = clock;
    }

    /**
     * Reserva un intento para este email y esta IP, o lanza TooManyLoginAttemptsException si cualquiera de los
     * dos ya ha agotado su cupo (en ese caso no se reserva nada).
     */
    public void acquire(String email, String ip) {
        Instant now = clock.instant();
        String emailKey = normalize(email);

        long emailRetry = reserve(byEmail, emailKey, maxPerEmail, now);
        if (emailRetry > 0) {
            throw new TooManyLoginAttemptsException(emailRetry);
        }
        long ipRetry = reserve(byIp, ip, maxPerIp, now);
        if (ipRetry > 0) {
            release(byEmail, emailKey); // la reserva del email no llegó a usarse
            throw new TooManyLoginAttemptsException(ipRetry);
        }
    }

    /**
     * Login correcto: el contador del email vuelve a cero (quien acierta la contraseña es el dueño de la cuenta)
     * y a la IP solo se le devuelve su propia reserva, para que un atacante no pueda "limpiar" su IP
     * entrando en una cuenta suya entre intento e intento.
     */
    public void onSuccess(String email, String ip) {
        byEmail.remove(normalize(email));
        release(byIp, ip);
    }

    /** Borra las ventanas caducadas para que la memoria no crezca sin límite. */
    @Scheduled(fixedRateString = "${app.login-limit.purge-interval}")
    public void purgeExpired() {
        Instant now = clock.instant();
        byEmail.values().removeIf(w -> isExpired(w, now));
        byIp.values().removeIf(w -> isExpired(w, now));
    }

    int trackedKeys() {
        return byEmail.size() + byIp.size();
    }

    /**
     * Suma el intento de forma atómica (compute bloquea esa clave del mapa mientras se ejecuta).
     * Devuelve 0 si se ha reservado, o los segundos que faltan para poder reintentar si el cupo está agotado.
     */
    private long reserve(Map<String, Window> counters, String key, int max, Instant now) {
        long[] retryAfter = {0};
        counters.compute(key, (k, current) -> {
            if (current == null || isExpired(current, now)) {
                return new Window(now, 1);
            }
            if (current.attempts() >= max) {
                retryAfter[0] = secondsUntilExpiry(current, now);
                return current;
            }
            return new Window(current.start(), current.attempts() + 1);
        });
        return retryAfter[0];
    }

    private void release(Map<String, Window> counters, String key) {
        counters.computeIfPresent(key, (k, current) ->
                current.attempts() <= 1 ? null : new Window(current.start(), current.attempts() - 1));
    }

    private boolean isExpired(Window w, Instant now) {
        return !now.isBefore(w.start().plus(window));
    }

    private long secondsUntilExpiry(Window w, Instant now) {
        long millis = Duration.between(now, w.start().plus(window)).toMillis();
        return Math.max(1, (millis + 999) / 1000); // redondeo hacia arriba: nunca invitar a reintentar antes de tiempo
    }

    private String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT); // "Ana@x.com" y "ana@x.com" son la misma cuenta
    }
}
