package com.dariom.wds.it;

import static com.dariom.wds.it.IntegrationTestHelper.CSRF_HEADER_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.http.HttpHeaders.LOCATION;
import static org.springframework.http.HttpHeaders.SET_COOKIE;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import tools.jackson.databind.ObjectMapper;
import jakarta.annotation.Resource;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.web.WebAttributes;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

// a real server: with a mock servlet context, Boot ignores server.servlet.session.cookie.*
@SpringBootTest(webEnvironment = RANDOM_PORT)
@AutoConfigureMockMvc
@Transactional
class AuthFlowIT extends AbstractRedisTest {

  private static final String ME_URL = "/api/v1/users/me";
  private static final String ROOMS_URL = "/api/v1/rooms";

  @Resource
  private ObjectMapper objectMapper;

  @Resource
  private MockMvc mockMvc;

  @Resource
  private IntegrationTestHelper itHelper;

  @Value("${server.servlet.session.cookie.name}")
  private String sessionCookieName;

  @Test
  void protectedEndpoint_withoutSession_returns401() throws Exception {
    // Act / Assert
    mockMvc.perform(get(ME_URL))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
        .andExpect(jsonPath("$.message").doesNotExist());
  }

  @Test
  void protectedEndpoint_withSession_returnsCurrentUserAndRoles() throws Exception {
    // Arrange
    var user = itHelper.createUser("11111111-1111-1111-1111-111111111111", "user@test.com", "User");

    // Act / Assert
    mockMvc.perform(get(ME_URL).with(itHelper.userAuthentication(user)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(user.getId().toString()))
        .andExpect(jsonPath("$.email").value("user@test.com"))
        .andExpect(jsonPath("$.roles[0]").value("USER"));
  }

  @Test
  void unsafeEndpoint_withoutCsrf_returns403() throws Exception {
    // Arrange
    var user = itHelper.createUser("22222222-2222-2222-2222-222222222222", "csrf@test.com", "CSRF");

    // Act / Assert
    mockMvc.perform(post(ROOMS_URL)
            .with(itHelper.userAuthentication(user))
            .contentType(APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of("language", "IT", "rounds", 5))))
        .andExpect(status().isForbidden())
        .andExpect(content().contentTypeCompatibleWith(APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("FORBIDDEN"))
        .andExpect(jsonPath("$.message").doesNotExist());
  }

  @Test
  void unsafeEndpoint_withCsrf_succeeds() throws Exception {
    // Arrange
    var user = itHelper.createUser("33333333-3333-3333-3333-333333333333", "safe@test.com", "Safe");

    // Act / Assert
    itHelper.createRoom(itHelper.userAuthentication(user), Map.of("language", "IT", "rounds", 5))
        .andExpect(status().isCreated());
  }

  @Test
  void logout_invalidatesSessionAndClearsCookies() throws Exception {
    // Arrange
    var user = itHelper.createUser("44444444-4444-4444-4444-444444444444", "logout@test.com", "Logout");
    var authenticated = mockMvc.perform(get(ME_URL).with(itHelper.userAuthentication(user)))
        .andExpect(status().isOk())
        .andReturn();
    var sessionCookie = authenticated.getResponse().getCookie(sessionCookieName);
    assertThat(sessionCookie).isNotNull();
    mockMvc.perform(get(ME_URL).cookie(sessionCookie))
        .andExpect(status().isOk());
    var csrfCookie = itHelper.fetchCsrfCookie();

    // Act
    var logout = mockMvc.perform(post("/auth/logout")
            .cookie(sessionCookie, csrfCookie)
            .header(CSRF_HEADER_NAME, csrfCookie.getValue()))
        .andExpect(status().isNoContent())
        .andReturn();

    // Assert
    mockMvc.perform(get(ME_URL).cookie(sessionCookie))
        .andExpect(status().isUnauthorized());
    var setCookies = logout.getResponse().getHeaders(SET_COOKIE);
    assertThat(setCookies).anyMatch(cookie -> cookie.startsWith(sessionCookieName + "=")
        && cookie.contains("Max-Age=0"));
    assertThat(setCookies).anyMatch(cookie -> cookie.startsWith("WD-XSRF-TOKEN=")
        && cookie.contains("Max-Age=0"));
  }

  @Test
  void login_thatFails_returns401WithoutKeepingTheExceptionInTheSession() throws Exception {
    mockMvc.perform(get("/login/oauth2/code/google").param("code", "x").param("state", "unknown"))
        .andExpect(status().isUnauthorized())
        .andExpect(request().sessionAttributeDoesNotExist(WebAttributes.AUTHENTICATION_EXCEPTION));
  }

  @Test
  void loginStart_behindPrefixStrippingProxy_keepsPrefixInRedirectUri() throws Exception {
    mockMvc.perform(get("/oauth2/authorization/google")
            .header("X-Forwarded-Prefix", "/wordle-duel-service"))
        .andExpect(header().string(LOCATION,
            containsString("/wordle-duel-service/login/oauth2/code/google")));
  }
}
