package com.krishlab.categoryseo.config;

import com.krishlab.categoryseo.catalog.CatalogEventPublishException;
import com.krishlab.categoryseo.category.CategorySeoNotFoundException;
import com.krishlab.categoryseo.seo.ProductGoneException;
import com.krishlab.categoryseo.seo.SeoPageNotFoundException;
import com.krishlab.categoryseo.seo.SeoRedirectNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.io.CharConversionException;
import java.nio.charset.CharacterCodingException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.kafka.KafkaException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.model.S3Exception;

/** Global RFC 9457 {@link ProblemDetail} exception handler for REST endpoints. */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ProblemDetail handleMethodArgumentNotValid(
      MethodArgumentNotValidException ex, HttpServletRequest request) {

    List<Map<String, String>> errors =
        ex.getBindingResult().getFieldErrors().stream()
            .map(fe -> fieldError(fe.getField(), fe.getDefaultMessage()))
            .toList();

    ProblemDetail problem =
        baseProblem(
            HttpStatus.BAD_REQUEST, "Validation Failed", "Request body validation failed", request);
    problem.setProperty("errors", errors);
    return problem;
  }

  @ExceptionHandler(HandlerMethodValidationException.class)
  public ProblemDetail handleHandlerMethodValidation(
      HandlerMethodValidationException ex, HttpServletRequest request) {

    List<Map<String, String>> errors =
        ex.getParameterValidationResults().stream()
            .flatMap(result -> {
              String paramName = result.getMethodParameter().getParameterName();
              String field = paramName != null ? paramName : "parameter";
              return result.getResolvableErrors().stream()
                  .map(err -> fieldError(field, err.getDefaultMessage()));
            })
            .toList();

    ProblemDetail problem =
        baseProblem(
            HttpStatus.BAD_REQUEST,
            "Validation Failed",
            "Request parameter validation failed",
            request);
    problem.setProperty("errors", errors);
    return problem;
  }

  @ExceptionHandler(ConstraintViolationException.class)
  public ProblemDetail handleConstraintViolation(
      ConstraintViolationException ex, HttpServletRequest request) {

    List<Map<String, String>> errors =
        ex.getConstraintViolations().stream().map(this::violationError).toList();

    ProblemDetail problem =
        baseProblem(
            HttpStatus.BAD_REQUEST, "Validation Failed", "Constraint validation failed", request);
    problem.setProperty("errors", errors);
    return problem;
  }

  @ExceptionHandler({
    SeoPageNotFoundException.class,
    SeoRedirectNotFoundException.class,
    CategorySeoNotFoundException.class,
    NoResourceFoundException.class
  })
  public ProblemDetail handleNotFound(Exception ex, HttpServletRequest request) {
    return baseProblem(HttpStatus.NOT_FOUND, "Resource Not Found", ex.getMessage(), request);
  }

  @ExceptionHandler(ProductGoneException.class)
  public ProblemDetail handleGone(ProductGoneException ex, HttpServletRequest request) {
    return baseProblem(HttpStatus.GONE, "Product Discontinued", ex.getMessage(), request);
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ProblemDetail handleHttpMessageNotReadable(
      HttpMessageNotReadableException ex, HttpServletRequest request) {
    log.warn("Unreadable HTTP request body on path={}", request.getRequestURI());
    String detail =
        isCharacterEncodingError(ex)
            ? "Request body contains invalid character encoding. Please send valid UTF-8 JSON."
            : "Request body is missing or contains malformed JSON.";
    return baseProblem(HttpStatus.BAD_REQUEST, "Malformed Request Body", detail, request);
  }

  @ExceptionHandler(IllegalArgumentException.class)
  public ProblemDetail handleIllegalArgument(
      IllegalArgumentException ex, HttpServletRequest request) {
    return baseProblem(HttpStatus.BAD_REQUEST, "Invalid Request", ex.getMessage(), request);
  }

  @ExceptionHandler({S3Exception.class, SdkClientException.class})
  public ProblemDetail handleS3Error(Exception ex, HttpServletRequest request) {
    log.error("S3 downstream failure on path={}", request.getRequestURI(), ex);
    return baseProblem(
        HttpStatus.BAD_GATEWAY,
        "Upstream Storage Error",
        "Failed to communicate with object storage service.",
        request);
  }

  @ExceptionHandler(KafkaException.class)
  public ProblemDetail handleKafkaError(KafkaException ex, HttpServletRequest request) {
    log.error("Kafka downstream failure on path={}", request.getRequestURI(), ex);
    return baseProblem(
        HttpStatus.BAD_GATEWAY,
        "Upstream Messaging Error",
        "Failed to publish event to messaging broker.",
        request);
  }

  @ExceptionHandler(CatalogEventPublishException.class)
  public ProblemDetail handleCatalogEventPublish(
      CatalogEventPublishException ex, HttpServletRequest request) {
    log.error("Catalog event publishing failed for path={}", request.getRequestURI(), ex);
    return baseProblem(
        HttpStatus.SERVICE_UNAVAILABLE,
        "Catalog event publishing failed",
        "The catalog event could not be accepted. Please try again later.",
        request);
  }

  @ExceptionHandler(AsyncRequestTimeoutException.class)
  public ProblemDetail handleAsyncTimeout(
      AsyncRequestTimeoutException ex, HttpServletRequest request) {
    log.warn("Async request timed out on path={}", request.getRequestURI());
    return baseProblem(
        HttpStatus.SERVICE_UNAVAILABLE,
        "Request Timeout",
        "The request timed out while waiting for an upstream response.",
        request);
  }

  @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
  public ProblemDetail handleMethodNotSupported(
      HttpRequestMethodNotSupportedException ex, HttpServletRequest request) {
    return baseProblem(
        HttpStatus.METHOD_NOT_ALLOWED, "Method Not Allowed", ex.getMessage(), request);
  }

  @ExceptionHandler(Exception.class)
  public ProblemDetail handleUnexpected(Exception ex, HttpServletRequest request) {
    // Preserve Spring MVC's own 4xx/5xx ErrorResponse status codes (404, 405, 406, 415, etc.).
    if (ex instanceof ErrorResponse errorResponse) {
      ProblemDetail body = errorResponse.getBody();
      HttpStatus status = HttpStatus.resolve(errorResponse.getStatusCode().value());
      String title =
          body.getTitle() != null
              ? body.getTitle()
              : (status != null ? status.getReasonPhrase() : "Request Error");
      String detail =
          body.getDetail() != null ? body.getDetail() : "Request could not be processed.";
      ProblemDetail problem =
          ProblemDetail.forStatusAndDetail(errorResponse.getStatusCode(), detail);
      problem.setTitle(title);
      problem.setProperty("timestamp", Instant.now());
      problem.setProperty("path", request.getRequestURI());
      return problem;
    }
    log.error("Unhandled exception on path={}", request.getRequestURI(), ex);
    return baseProblem(
        HttpStatus.INTERNAL_SERVER_ERROR,
        "Internal Server Error",
        "An unexpected error occurred.",
        request);
  }

  private static boolean isCharacterEncodingError(Throwable error) {
    Throwable current = error;
    int depth = 0;
    while (current != null && depth < 10) {
      if (current instanceof CharacterCodingException
          || current instanceof CharConversionException) {
        return true;
      }
      String message = current.getMessage();
      if (message != null && message.toLowerCase(Locale.ROOT).contains("utf-8")) {
        return true;
      }
      current = current.getCause();
      depth++;
    }
    return false;
  }

  private ProblemDetail baseProblem(
      HttpStatus status, String title, String detail, HttpServletRequest request) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setTitle(title);
    problem.setProperty("timestamp", Instant.now());
    problem.setProperty("path", request.getRequestURI());
    return problem;
  }

  private Map<String, String> violationError(ConstraintViolation<?> violation) {
    return fieldError(violation.getPropertyPath().toString(), violation.getMessage());
  }

  private Map<String, String> fieldError(String field, String message) {
    Map<String, String> entry = new LinkedHashMap<>();
    entry.put("field", field);
    entry.put("message", message != null ? message : "invalid value");
    return entry;
  }
}
