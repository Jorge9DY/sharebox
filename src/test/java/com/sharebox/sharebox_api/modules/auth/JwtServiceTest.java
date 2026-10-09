package com.sharebox.sharebox_api.modules.auth;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    @Test
    void secretoVacio_noArrancaYExplicaQueHacer() {
        // Lo que llega si docker compose no encuentra JWT_SECRET (${JWT_SECRET:-})
        assertThatThrownBy(() -> new JwtService("", 60))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET no está definido o es demasiado corto (0 bytes; mínimo 32)");
    }

    @Test
    void secretoDe31Bytes_seRechaza() {
        assertThatThrownBy(() -> new JwtService("a".repeat(31), 60))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void secretoDe32Bytes_generaYValidaTokens() {
        JwtService jwtService = new JwtService("a".repeat(32), 60);

        String token = jwtService.generateToken(42L);

        assertThat(jwtService.extractUserId(token)).isEqualTo(42L);
    }
}
