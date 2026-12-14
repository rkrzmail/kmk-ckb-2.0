package com.kmkbe.config;

import com.kmkbe.core.callback.UnauthorizedEntryPoint;
import com.kmkbe.core.middleware.ApiKeyAuthenticationFilter;
import com.kmkbe.core.middleware.JwtAuthenticationFilter;
import com.kmkbe.core.service.ApiKeyAuthenticationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.ObjectPostProcessor;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.WebSecurityCustomizer;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.DefaultSecurityFilterChain;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.cors.CorsConfigurationSource;

import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.HashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SecurityConfigTest {

  @Mock AuthenticationProvider authenticationProvider;
  @Mock JwtAuthenticationFilter jwtAuthenticationFilter;
  @Mock UserDetailsService userDetailsService;
  @Mock UnauthorizedEntryPoint unauthorizedEntryPoint;

  private SecurityConfig config;

  @BeforeEach
  void setUp() throws Exception {
    var kpg = KeyPairGenerator.getInstance("RSA");
    kpg.initialize(2048);
    var kp = kpg.generateKeyPair();
    RsaKeyConfigProperties rsaProps = new RsaKeyConfigProperties((RSAPublicKey) kp.getPublic(), (RSAPrivateKey) kp.getPrivate());
    config = new SecurityConfig(authenticationProvider, jwtAuthenticationFilter, rsaProps, userDetailsService, unauthorizedEntryPoint);
    ReflectionTestUtils.setField(config, "profileActives", "dev");
    ReflectionTestUtils.setField(config, "apiKey", "test-api-key");
  }

  @Test
  void webSecurityCustomizerIgnoresExpectedPaths() {
    WebSecurityCustomizer customizer = config.webSecurityCustomizer();
    var web = mock(org.springframework.security.config.annotation.web.builders.WebSecurity.class, RETURNS_DEEP_STUBS);
    customizer.customize(web);
    verify(web).ignoring();
  }

  @Test
  void customFilterRegistration() {
    var registration = config.customFilter();
    assertThat(registration.getFilter()).isInstanceOf(CustomFilter.class);
    assertThat(registration.getUrlPatterns()).containsExactly("/api/*");
    assertThat(registration.getOrder()).isEqualTo(1);
  }

  @Test
  void corsConfigurationSourceAllowsExpectedMethods() {
    CorsConfigurationSource source = config.corsConfigurationSource();
    var cors = source.getCorsConfiguration(new org.springframework.mock.web.MockHttpServletRequest());
    assertThat(cors).isNotNull();
    assertThat(cors.getAllowedMethods()).contains("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");
    assertThat(cors.getAllowedOriginPatterns()).contains("*");
    assertThat(cors.getAllowCredentials()).isTrue();
  }

  @Test
  void jwtDecoderAndEncoderCreated() {
    assertThat(config.jwtDecoder()).isNotNull();
    assertThat(config.jwtEncoder()).isNotNull();
  }

  @Test
  void logoutHandlerCreated() {
    assertThat(config.logoutHandler()).isInstanceOf(SecurityContextLogoutHandler.class);
  }

  @Test
  void securityFilterChainConfiguresApiKeyAuthenticationManager() throws Exception {
    HttpSecurity http = mock(HttpSecurity.class, RETURNS_DEEP_STUBS);
    DefaultSecurityFilterChain chain = mock(DefaultSecurityFilterChain.class);
    when(http.build()).thenReturn(chain);

    assertThat(config.securityFilterChain(http)).isSameAs(chain);

    ApiKeyAuthenticationFilter filter =
      (ApiKeyAuthenticationFilter) ReflectionTestUtils.getField(config, "apiKeyAuthenticationFilter");
    AuthenticationManager manager = ReflectionTestUtils.invokeMethod(filter, "getAuthenticationManager");

    Authentication accepted = manager.authenticate(new UsernamePasswordAuthenticationToken("test-api-key", null));
    assertThat(accepted).isInstanceOf(ApiKeyAuthenticationService.class);
    assertThat(accepted.isAuthenticated()).isTrue();

    Authentication wrong = new UsernamePasswordAuthenticationToken("wrong-key", null);
    Authentication rejected = manager.authenticate(wrong);
    assertThat(rejected).isSameAs(wrong);
    assertThat(rejected.isAuthenticated()).isFalse();

    Authentication nullPrincipal = mock(Authentication.class);
    when(nullPrincipal.getPrincipal()).thenReturn(null);
    Authentication nullRejected = manager.authenticate(nullPrincipal);
    assertThat(nullRejected).isSameAs(nullPrincipal);
    assertThat(nullRejected.isAuthenticated()).isFalse();
  }

}
