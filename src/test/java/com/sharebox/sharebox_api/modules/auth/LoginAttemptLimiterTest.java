package com.sharebox.sharebox_api.modules.auth;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginAttemptLimiterTest {

    /** Reloj que solo avanza cuando el test lo pide: permite probar ventanas de 15 min al instante. */
    static class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-10-09T10:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    private static final Duration WINDOW = Duration.ofMinutes(15);

    private final MutableClock clock = new MutableClock();
    private final LoginAttemptLimiter limiter = new LoginAttemptLimiter(5, 20, WINDOW, clock);

    private void fail(String email, String ip, int times) {
        for (int i = 0; i < times; i++) {
            limiter.acquire(email, ip); // reserva sin onSuccess = intento fallido
        }
    }

    @Test
    void cincoFallosPorEmail_elSextoSeBloqueaConRetryAfterHastaElFinDeLaVentana() {
        fail("ana@example.com", "1.1.1.1", 5);

        assertThatThrownBy(() -> limiter.acquire("ana@example.com", "1.1.1.1"))
                .isInstanceOfSatisfying(TooManyLoginAttemptsException.class,
                        ex -> assertThat(ex.getRetryAfterSeconds()).isEqualTo(900)); // 15 min
    }

    @Test
    void retryAfterDisminuyeConElTiempo_yAlCaducarLaVentanaSePuedeReintentar() {
        fail("ana@example.com", "1.1.1.1", 5);

        clock.advance(Duration.ofMinutes(10));
        assertThatThrownBy(() -> limiter.acquire("ana@example.com", "1.1.1.1"))
                .isInstanceOfSatisfying(TooManyLoginAttemptsException.class,
                        ex -> assertThat(ex.getRetryAfterSeconds()).isEqualTo(300));

        clock.advance(Duration.ofMinutes(5));
        assertThatCode(() -> limiter.acquire("ana@example.com", "1.1.1.1")).doesNotThrowAnyException();
    }

    @Test
    void loginCorrecto_reiniciaElContadorDelEmail() {
        fail("ana@example.com", "1.1.1.1", 4);
        limiter.acquire("ana@example.com", "1.1.1.1");
        limiter.onSuccess("ana@example.com", "1.1.1.1");

        fail("ana@example.com", "1.1.1.1", 5); // vuelve a tener sus 5 intentos
        assertThatThrownBy(() -> limiter.acquire("ana@example.com", "1.1.1.1"))
                .isInstanceOf(TooManyLoginAttemptsException.class);
    }

    @Test
    void elEmailNoDistingueMayusculas() {
        fail("Ana@Example.com", "1.1.1.1", 5);

        assertThatThrownBy(() -> limiter.acquire("ana@example.com", "1.1.1.1"))
                .isInstanceOf(TooManyLoginAttemptsException.class);
    }

    @Test
    void veinteFallosDesdeUnaIpConEmailsDistintos_bloqueanEsaIp_peroNoOtras() {
        for (int i = 0; i < 20; i++) {
            limiter.acquire("victima" + i + "@example.com", "6.6.6.6"); // password spraying
        }

        assertThatThrownBy(() -> limiter.acquire("otra@example.com", "6.6.6.6"))
                .isInstanceOf(TooManyLoginAttemptsException.class);
        assertThatCode(() -> limiter.acquire("otra@example.com", "7.7.7.7")).doesNotThrowAnyException();
    }

    @Test
    void siLaIpEstaBloqueada_elIntentoNoGastaElCupoDelEmail() {
        for (int i = 0; i < 20; i++) {
            limiter.acquire("v" + i + "@example.com", "6.6.6.6");
        }
        for (int i = 0; i < 10; i++) {
            assertThatThrownBy(() -> limiter.acquire("bea@example.com", "6.6.6.6"))
                    .isInstanceOf(TooManyLoginAttemptsException.class);
        }

        // Desde otra IP, Bea conserva sus 5 intentos: los rechazos anteriores no se le han contado
        fail("bea@example.com", "8.8.8.8", 5);
        assertThatThrownBy(() -> limiter.acquire("bea@example.com", "8.8.8.8"))
                .isInstanceOf(TooManyLoginAttemptsException.class);
    }

    @Test
    void unLoginCorrectoSoloDevuelveSuPropiaReservaDeIp_noLimpiaLosFallosAnteriores() {
        for (int i = 0; i < 19; i++) {
            limiter.acquire("v" + i + "@example.com", "6.6.6.6");
        }
        // El atacante entra en SU cuenta para intentar "limpiar" la IP
        limiter.acquire("atacante@example.com", "6.6.6.6");
        limiter.onSuccess("atacante@example.com", "6.6.6.6");

        limiter.acquire("v19@example.com", "6.6.6.6"); // fallo nº 20: aún permitido
        assertThatThrownBy(() -> limiter.acquire("v20@example.com", "6.6.6.6"))
                .isInstanceOf(TooManyLoginAttemptsException.class);
    }

    @Test
    void purgeExpired_borraSoloLasVentanasCaducadas() {
        fail("vieja@example.com", "1.1.1.1", 1);
        clock.advance(Duration.ofMinutes(10));
        fail("nueva@example.com", "2.2.2.2", 1);
        assertThat(limiter.trackedKeys()).isEqualTo(4); // 2 emails + 2 IPs

        clock.advance(Duration.ofMinutes(6)); // la "vieja" ya tiene 16 min, la "nueva" 6
        limiter.purgeExpired();

        assertThat(limiter.trackedKeys()).isEqualTo(2);
    }

    /**
     * 100 intentos simultáneos contra el mismo email (cada uno desde una IP distinta, como haría una botnet):
     * deben pasar exactamente 5. Con un "comprobar y luego sumar" no atómico pasarían más.
     */
    @Test
    void intentosSimultaneos_noSuperanElLimite() throws Exception {
        int threads = 100;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                String ip = "10.0.0." + i;
                results.add(pool.submit(() -> {
                    start.await();
                    try {
                        limiter.acquire("objetivo@example.com", ip);
                        return true;
                    } catch (TooManyLoginAttemptsException blocked) {
                        return false;
                    }
                }));
            }
            start.countDown();

            int acquired = 0;
            for (Future<Boolean> result : results) {
                if (result.get()) {
                    acquired++;
                }
            }
            assertThat(acquired).as("intentos admitidos de %d simultáneos", threads).isEqualTo(5);
        } finally {
            pool.shutdownNow();
        }
    }
}
