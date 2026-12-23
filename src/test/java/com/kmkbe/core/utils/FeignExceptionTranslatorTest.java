package com.kmkbe.core.utils;

import feign.FeignException;
import feign.Request;
import feign.RetryableException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FeignExceptionTranslatorTest {

  private static final String URL = "http://10.144.250.13:5000/api/los/v1/Generic/GetPagingObjectBySQL";

  @Test
  void timeoutMessageMentionsTimeoutWithoutLeakingHost() {
    RetryableException timeout = new RetryableException(
      -1,
      "Read timed out executing POST " + URL,
      Request.HttpMethod.POST,
      (Date) null,
      request()
    );

    RuntimeException translated = FeignExceptionTranslator.toRuntimeException("Confins", "inquiryAgreement", URL, timeout);

    assertThat(translated.getMessage()).contains("Timeout");
    assertThat(translated.getMessage()).contains("inquiryAgreement");
    assertThat(translated.getMessage()).contains("/api/los/v1/Generic/GetPagingObjectBySQL");
    assertThat(translated.getMessage()).doesNotContain("10.144.250.13");
    assertThat(translated.getCause()).isSameAs(timeout);
  }

  @Test
  void httpErrorUsesBodyMessageAndStatus() {
    FeignException error = new FeignException.BadRequest(
      "bad request",
      request(),
      "{\"message\":\"Agreement tidak ditemukan\"}".getBytes(StandardCharsets.UTF_8),
      Map.of()
    );

    RuntimeException translated = FeignExceptionTranslator.toRuntimeException("Confins", "inquiryAgreement", URL, error);

    assertThat(translated.getMessage()).contains("HTTP 400");
    assertThat(translated.getMessage()).contains("Agreement tidak ditemukan");
    assertThat(translated.getMessage()).doesNotContain("10.144.250.13");
    assertThat(translated.getCause()).isSameAs(error);
  }

  @Test
  void httpErrorWithoutMessageFallsBackToRawBodySnippet() {
    FeignException error = new FeignException.InternalServerError(
      "server error",
      request(),
      "{\"statusCode\":500}".getBytes(StandardCharsets.UTF_8),
      Map.of()
    );

    RuntimeException translated = FeignExceptionTranslator.toRuntimeException("Confins", "inquiryAgreement", URL, error);

    assertThat(translated.getMessage()).contains("HTTP 500");
    assertThat(translated.getCause()).isSameAs(error);
  }

  private static Request request() {
    return Request.create(Request.HttpMethod.POST,
      "http://confins",
      Map.of(), null, StandardCharsets.UTF_8, null);
  }
}
