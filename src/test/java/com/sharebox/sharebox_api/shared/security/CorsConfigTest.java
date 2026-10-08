package com.sharebox.sharebox_api.shared.security;

import org.junit.jupiter.api.Test;
import org.springframework.core.convert.support.DefaultConversionService;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CorsConfigTest {

    private final CorsConfig corsConfig = new CorsConfig();

    private CorsConfiguration configFor(List<String> allowedOrigins, String path) {
        CorsConfigurationSource source = corsConfig.corsConfigurationSource(allowedOrigins);
        return source.getCorsConfiguration(new MockHttpServletRequest("GET", path));
    }

    @Test
    void origenPermitido_seAcepta_yOrigenNoPermitido_seRechaza() {
        CorsConfiguration config = configFor(List.of("https://sharebox-front.example"), "/api/groups");

        assertThat(config.checkOrigin("https://sharebox-front.example")).isEqualTo("https://sharebox-front.example");
        assertThat(config.checkOrigin("https://atacante.example")).isNull();
        assertThat(config.checkHttpMethod(HttpMethod.PATCH)).isNotNull();
    }

    @Test
    void sinOrigenesConfigurados_ningunoSeAcepta() {
        CorsConfiguration config = configFor(List.of(), "/api/groups");

        assertThat(config.checkOrigin("https://sharebox-front.example")).isNull();
    }

    /**
     * La variable CORS_ALLOWED_ORIGINS llega como texto: comprobamos cómo lo convierte Spring a List<String>
     * (la misma conversión que hace @Value), incluidos espacios tras las comas y el valor vacío.
     */
    @Test
    void conversionDelTextoDeLaVariableDeEntorno_aLista() {
        DefaultConversionService conversion = new DefaultConversionService();

        @SuppressWarnings("unchecked")
        List<String> two = conversion.convert("https://a.example, https://b.example", List.class);
        @SuppressWarnings("unchecked")
        List<String> empty = conversion.convert("", List.class);

        assertThat(two).containsExactly("https://a.example", "https://b.example");
        assertThat(empty).isEmpty();
    }
}
