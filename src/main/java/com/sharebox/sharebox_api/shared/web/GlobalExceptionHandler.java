package com.sharebox.sharebox_api.shared.web;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.Instant;
import java.util.stream.Collectors;

/**
 * Traduce cualquier excepción que salga de un controller al formato de error único de la API.
 * <p>
 * Hereda de ResponseEntityExceptionHandler, que ya sabe qué código HTTP corresponde a cada excepción
 * del propio Spring MVC (JSON malformado, parámetro ausente, método no permitido...). Todas acaban en
 * handleExceptionInternal, que es el único punto donde las convertimos a nuestro ErrorResponse.
 * <p>
 * No ve los errores de autenticación: esos ocurren en la cadena de filtros de Spring Security, antes de
 * llegar a ningún controller (ver JsonAuthenticationEntryPoint).
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> handleApiException(ApiException ex, HttpServletRequest request) {
        ErrorResponse body = new ErrorResponse(Instant.now(), ex.getStatus().value(), ex.getErrorCode(),
                ex.getMessage(), request.getRequestURI());
        // Cabeceras propias de la excepción (p. ej. Retry-After en un 429); vacías en la mayoría.
        return ResponseEntity.status(ex.getStatus()).headers(ex.getHeaders()).body(body);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleDataIntegrityViolation(DataIntegrityViolationException ex, HttpServletRequest request) {
        return build(HttpStatus.CONFLICT, "DATA_INTEGRITY_VIOLATION",
                "La operación viola una restricción de integridad de datos.", request.getRequestURI());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception ex, HttpServletRequest request) {
        // Es el único caso en el que el cliente no puede hacer nada: hay que dejar rastro para poder investigarlo.
        log.error("Error inesperado en {} {}", request.getMethod(), request.getRequestURI(), ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Ha ocurrido un error inesperado.", request.getRequestURI());
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode statusCode, WebRequest request) {
        HttpStatus status = HttpStatus.valueOf(statusCode.value());
        ErrorResponse errorBody = new ErrorResponse(Instant.now(), status.value(), errorCodeFor(ex, status),
                messageFor(ex, status), ((ServletWebRequest) request).getRequest().getRequestURI());
        // super conserva las cabeceras que Spring ya preparó (p. ej. "Allow" en un 405) y el resto de su lógica.
        return super.handleExceptionInternal(ex, errorBody, headers, statusCode, request);
    }

    private String errorCodeFor(Exception ex, HttpStatus status) {
        return switch (ex) {
            case MethodArgumentNotValidException _ -> "VALIDATION_ERROR";
            case HandlerMethodValidationException _ -> "VALIDATION_ERROR";
            case HttpMessageNotReadableException _ -> "MALFORMED_REQUEST";
            case MissingServletRequestParameterException _ -> "MISSING_PARAMETER";
            case MethodArgumentTypeMismatchException _ -> "INVALID_PARAMETER";
            default -> status.name(); // METHOD_NOT_ALLOWED, UNSUPPORTED_MEDIA_TYPE, NOT_FOUND...
        };
    }

    private String messageFor(Exception ex, HttpStatus status) {
        return switch (ex) {
            case MethodArgumentNotValidException e -> e.getBindingResult().getFieldErrors().stream()
                    .map(fieldError -> fieldError.getField() + ": " + fieldError.getDefaultMessage())
                    .collect(Collectors.joining("; "));
            case HandlerMethodValidationException e -> e.getParameterValidationResults().stream()
                    .flatMap(result -> result.getResolvableErrors().stream()
                            .map(error -> result.getMethodParameter().getParameterName() + ": " + error.getDefaultMessage()))
                    .collect(Collectors.joining("; "));
            case HttpMessageNotReadableException _ ->
                    "El cuerpo de la petición falta, no es JSON válido o contiene un valor no permitido.";
            case MissingServletRequestParameterException e ->
                    "Falta el parámetro obligatorio '" + e.getParameterName() + "'.";
            case MethodArgumentTypeMismatchException e ->
                    "El parámetro '" + e.getName() + "' tiene un valor no válido: '" + e.getValue() + "'.";
            case HttpRequestMethodNotSupportedException e ->
                    "El método " + e.getMethod() + " no está permitido en esta ruta.";
            case HttpMediaTypeNotSupportedException e ->
                    "Tipo de contenido no soportado: " + e.getContentType() + ". Usa application/json.";
            case NoResourceFoundException _ -> "No existe la ruta solicitada.";
            default -> status.getReasonPhrase();
        };
    }

    private ResponseEntity<ErrorResponse> build(HttpStatus status, String errorCode, String message, String path) {
        ErrorResponse body = new ErrorResponse(Instant.now(), status.value(), errorCode, message, path);
        return ResponseEntity.status(status).body(body);
    }
}
