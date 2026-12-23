package com.kmkbe.core.utils;

import feign.FeignException;
import feign.RetryableException;

import java.net.URI;
import java.util.Map;

/**
 * Single translation point for Feign failures, shared by every remote service.
 *
 * <p>Two cases are distinguished because an {@link feign.codec.ErrorDecoder} never sees
 * timeouts — those are thrown directly by Feign as {@link RetryableException}:
 * <ul>
 *   <li>Timeout / connectivity failure: message says Timeout explicitly.</li>
 *   <li>HTTP error status: message carries the status plus the upstream body message.</li>
 * </ul>
 * <p>The original exception is always preserved as cause so the global exception handlers
 * keep classifying timeouts as 504 and upstream errors as 502/503. Messages deliberately
 * contain only the endpoint path (never credentials or internal hosts) because services
 * may surface them to API consumers.
 */
public final class FeignExceptionTranslator {

  private static final int MAX_BODY_SNIPPET = 300;

  private FeignExceptionTranslator() {
  }

  public static RuntimeException toRuntimeException(String system, String action, String url, FeignException e) {
    return new RuntimeException(buildMessage(system, action, url, e), e);
  }

  static String buildMessage(String system, String action, String url, FeignException e) {
    String path = pathOf(url);
    if (isTimeout(e)) {
      return "Error while perform action to " + system
        + ". Detail: Timeout while " + action + " (" + path + "): " + shortTimeoutReason(e) + ".";
    }
    return "Error while perform action to " + system
      + ". Detail: HTTP " + e.status() + " while " + action + " (" + path + "): " + httpDetail(e) + ".";
  }

  public static boolean isTimeout(FeignException e) {
    if (e instanceof RetryableException || e.status() < 0) {
      return true;
    }
    Throwable current = e;
    while (current != null) {
      if (current instanceof java.net.SocketTimeoutException
        || current instanceof java.net.ConnectException
        || current instanceof java.net.UnknownHostException
        || current instanceof org.apache.hc.client5.http.ConnectTimeoutException
        || (current.getMessage() != null && (
          current.getMessage().contains("timed out")
            || current.getMessage().contains("Timeout")
            || current.getMessage().contains("Connection refused")
            || current.getMessage().contains("feign.RetryableException")))) {
        return true;
      }
      current = current.getCause();
    }
    return false;
  }

  private static String shortTimeoutReason(FeignException e) {
    Throwable current = e;
    while (current != null) {
      String message = current.getMessage();
      if (message != null) {
        if (message.contains("Read timed out")) {
          return "Read timed out";
        }
        if (message.contains("Connect timed out")) {
          return "Connect timed out";
        }
        if (message.contains("Connection refused")) {
          return "Connection refused";
        }
        if (message.contains("UnknownHost") || current instanceof java.net.UnknownHostException) {
          return "Unknown host";
        }
      }
      current = current.getCause();
    }
    return "no response within the configured connect/read timeout";
  }

  private static String httpDetail(FeignException e) {
    String body = e.contentUTF8();
    if (body == null || body.isBlank()) {
      return "empty response body";
    }
    Map<String, Object> errorObj = ObjectUtils.strToJson(body);
    if (errorObj != null && errorObj.get("message") != null) {
      return String.valueOf(errorObj.get("message"));
    }
    String snippet = body.length() > MAX_BODY_SNIPPET ? body.substring(0, MAX_BODY_SNIPPET) + "..." : body;
    return "unrecognized response body: " + snippet;
  }

  private static String pathOf(String url) {
    if (url == null || url.isBlank()) {
      return "unknown endpoint";
    }
    try {
      String path = URI.create(url).getPath();
      return path == null || path.isBlank() ? url : path;
    } catch (IllegalArgumentException ex) {
      return url;
    }
  }
}
