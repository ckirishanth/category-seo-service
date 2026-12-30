package com.krishlab.categoryseo.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.krishlab.categoryseo.seo.SeoPageNotFoundException;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.kafka.KafkaException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.model.S3Exception;

class GlobalExceptionHandlerTest {

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.standaloneSetup(new TestController())
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();
  }

  @Test
  void methodArgumentNotValidReturns400ProblemDetailWithFieldErrors() throws Exception {
    mockMvc
        .perform(
            post("/test/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"\",\"price\":-1.00}"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Validation Failed"))
        .andExpect(jsonPath("$.path").value("/test/validate"))
        .andExpect(jsonPath("$.timestamp").exists())
        .andExpect(jsonPath("$.errors.length()").value(2));
  }

  @Test
  void handlerMethodValidationExceptionReturns400ProblemDetail() throws Exception {
    mockMvc
        .perform(get("/test/param").param("name", " "))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.errors[0].field").value("name"));
  }

  @Test
  void constraintViolationReturns400ProblemDetail() throws Exception {
    mockMvc
        .perform(get("/test/constraint"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Validation Failed"));
  }

  @Test
  void seoPageNotFoundReturns404ProblemDetail() throws Exception {
    mockMvc
        .perform(get("/test/not-found"))
        .andExpect(status().isNotFound())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.title").value("Resource Not Found"))
        .andExpect(jsonPath("$.path").value("/test/not-found"))
        .andExpect(
            jsonPath("$.detail")
                .value("SEO page not found for locale='de_DE', productId='missing'"));
  }

  @Test
  void malformedJsonAndInvalidUtf8Return400ProblemDetailWithoutLeakingInternals() throws Exception {
    mockMvc
        .perform(
            post("/test/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{not-valid-json"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Malformed Request Body"))
        .andExpect(jsonPath("$.path").value("/test/validate"))
        .andExpect(jsonPath("$.timestamp").exists())
        .andExpect(
            jsonPath("$.detail").value("Request body is missing or contains malformed JSON."));

    byte[] windows1252Payload =
        new byte[] {
          '{',
          '"',
          't',
          'i',
          't',
          'l',
          'e',
          '"',
          ':',
          '"',
          'B',
          'l',
          (byte) 0xfc,
          't',
          'e',
          '"',
          ',',
          '"',
          'p',
          'r',
          'i',
          'c',
          'e',
          '"',
          ':',
          '1',
          '0',
          '}'
        };
    mockMvc
        .perform(
            post("/test/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content(windows1252Payload))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Malformed Request Body"))
        .andExpect(jsonPath("$.path").value("/test/validate"))
        .andExpect(jsonPath("$.timestamp").exists())
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "Request body contains invalid character encoding. Please send valid UTF-8 JSON."));
  }

  @Test
  void illegalArgumentReturns400ProblemDetail() throws Exception {
    mockMvc
        .perform(get("/test/illegal-arg"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(400))
        .andExpect(jsonPath("$.title").value("Invalid Request"))
        .andExpect(jsonPath("$.detail").value("Unsupported locale=xx_XX"));
  }

  @Test
  void s3AndSdkClientErrorsReturn502WithSafeMessage() throws Exception {
    mockMvc
        .perform(get("/test/s3-error"))
        .andExpect(status().isBadGateway())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(502))
        .andExpect(jsonPath("$.title").value("Upstream Storage Error"))
        .andExpect(
            jsonPath("$.detail").value("Failed to communicate with object storage service."));

    mockMvc
        .perform(get("/test/sdk-error"))
        .andExpect(status().isBadGateway())
        .andExpect(jsonPath("$.status").value(502))
        .andExpect(
            jsonPath("$.detail").value("Failed to communicate with object storage service."));
  }

  @Test
  void kafkaErrorReturns502WithSafeMessage() throws Exception {
    mockMvc
        .perform(get("/test/kafka-error"))
        .andExpect(status().isBadGateway())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(502))
        .andExpect(jsonPath("$.title").value("Upstream Messaging Error"))
        .andExpect(jsonPath("$.detail").value("Failed to publish event to messaging broker."));
  }

  @Test
  void asyncTimeoutReturns503ProblemDetailWithoutLeakingInternals() throws Exception {
    mockMvc
        .perform(get("/test/async-timeout"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(503))
        .andExpect(jsonPath("$.title").value("Request Timeout"))
        .andExpect(
            jsonPath("$.detail")
                .value("The request timed out while waiting for an upstream response."));
  }

  @Test
  void unexpectedExceptionReturns500WithoutLeakingInternalMessage() throws Exception {
    mockMvc
        .perform(get("/test/unexpected"))
        .andExpect(status().isInternalServerError())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(500))
        .andExpect(jsonPath("$.title").value("Internal Server Error"))
        .andExpect(jsonPath("$.detail").value("An unexpected error occurred."));
  }

  @Test
  void errorResponseExceptionPreservesOriginalHttpStatus() throws Exception {
    mockMvc
        .perform(get("/test/unsupported-media"))
        .andExpect(status().isUnsupportedMediaType())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(415));
  }

  @Test
  void wrongHttpMethodReturns405ProblemDetail() throws Exception {
    mockMvc
        .perform(post("/test/not-found"))
        .andExpect(status().isMethodNotAllowed())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(405));
  }

  @Test
  void noResourceFoundReturns404ProblemDetail() throws Exception {
    mockMvc
        .perform(get("/test/no-resource"))
        .andExpect(status().isNotFound())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.title").value("Resource Not Found"))
        .andExpect(jsonPath("$.path").value("/test/no-resource"))
        .andExpect(jsonPath("$.timestamp").exists());
  }

  record SamplePayload(@NotBlank String title, @DecimalMin("0.00") BigDecimal price) {}

  @RestController
  static class TestController {

    @PostMapping("/test/validate")
    void validate(@Valid @RequestBody SamplePayload payload) {}

    @GetMapping("/test/param")
    void param(@RequestParam @NotBlank String name) {}

    @GetMapping("/test/constraint")
    void constraint() {
      throw new ConstraintViolationException("invalid constraint", Set.of());
    }

    @GetMapping("/test/not-found")
    void notFound() {
      throw new SeoPageNotFoundException("de_DE", "missing");
    }

    @GetMapping("/test/illegal-arg")
    void illegalArg() {
      throw new IllegalArgumentException("Unsupported locale=xx_XX");
    }

    @GetMapping("/test/s3-error")
    void s3Error() {
      throw S3Exception.builder().message("internal secret bucket details").statusCode(500).build();
    }

    @GetMapping("/test/sdk-error")
    void sdkError() {
      throw SdkClientException.create("internal connection refused");
    }

    @GetMapping("/test/kafka-error")
    void kafkaError() {
      throw new KafkaException("internal broker credential details");
    }

    @GetMapping("/test/async-timeout")
    void asyncTimeout() throws AsyncRequestTimeoutException {
      throw new AsyncRequestTimeoutException();
    }

    @GetMapping("/test/unexpected")
    void unexpected() {
      throw new IllegalStateException("jdbc:postgresql://secret-internal-host/seodb password=nope");
    }

    @GetMapping("/test/unsupported-media")
    void unsupportedMedia() {
      throw new ResponseStatusException(
          org.springframework.http.HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported media type");
    }

    @GetMapping("/test/no-resource")
    void noResource() throws NoResourceFoundException {
      throw new NoResourceFoundException(HttpMethod.GET, "/missing/path", "missing/path");
    }
  }
}
