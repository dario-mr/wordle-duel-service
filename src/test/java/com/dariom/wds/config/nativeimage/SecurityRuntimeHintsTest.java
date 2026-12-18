package com.dariom.wds.config.nativeimage;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.predicate.RuntimeHintsPredicates;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.savedrequest.DefaultSavedRequest;

class SecurityRuntimeHintsTest {

  @Test
  void savedRequest_everySerializedClass_isRegisteredForSerialization() throws IOException {
    // Arrange
    var hints = new RuntimeHints();
    new SecurityRuntimeHints().registerHints(hints, getClass().getClassLoader());
    var request = new MockHttpServletRequest("GET", "/api/v1/rooms");
    request.setParameter("a", "1", "2");
    request.setCookies(new Cookie("name", "value"));
    request.addHeader("Accept-Language", "it-IT");

    // Act
    var serialized = serializedClasses(new DefaultSavedRequest(request));

    // Assert: a class missing here only fails in the native image, as a 500
    assertThat(serialized)
        .contains(DefaultSavedRequest.class)
        .allMatch(type -> RuntimeHintsPredicates.serialization()
            .onType(type)
            .test(hints));
  }

  private static Set<Class<?>> serializedClasses(Object value) throws IOException {
    var classes = new HashSet<Class<?>>();
    try (var out = new ObjectOutputStream(OutputStream.nullOutputStream()) {
      @Override
      protected void annotateClass(Class<?> type) {
        classes.add(type);
      }
    }) {
      out.writeObject(value);
    }
    return classes;
  }
}
