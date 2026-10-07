package com.sharebox.sharebox_api.shared.security;

import com.sharebox.sharebox_api.shared.web.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * Respuesta para una petición a un endpoint protegido que llega sin autenticar (sin token, o con un token
 * inválido o caducado: JwtAuthFilter no autentica y la petición sigue como anónima).
 * <p>
 * Esto ocurre en la cadena de filtros de Spring Security, antes de llegar a ningún controller, así que
 * el GlobalExceptionHandler no lo ve: el JSON se escribe aquí directamente, con el mismo formato.
 */
@Component
public class JsonAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final JsonMapper jsonMapper;

    public JsonAuthenticationEntryPoint(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        ErrorResponse body = new ErrorResponse(Instant.now(), HttpStatus.UNAUTHORIZED.value(), "UNAUTHORIZED",
                "Necesitas autenticarte: falta el token o no es válido.", request.getRequestURI());

        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        // RFC 9110: un 401 debe indicar qué esquema de autenticación espera el servidor.
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        jsonMapper.writeValue(response.getOutputStream(), body);
    }
}
