package com.dariom.wds.it;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.annotation.Resource;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AdminRoomListIT extends AbstractRedisTest {

  @Resource
  private MockMvc mockMvc;

  @Resource
  private IntegrationTestHelper itHelper;

  @Test
  void listRooms_withUnsetFilters_returnsRooms() throws Exception {
    // Arrange
    var user = itHelper.createUser("55555555-5555-5555-5555-555555555555", "list@test.com", "List");
    itHelper.createRoom(itHelper.userAuthentication(user), Map.of("language", "IT", "rounds", 5))
        .andExpect(status().isCreated());

    // Act / Assert
    mockMvc.perform(get("/admin/rooms").with(itHelper.adminAuthentication()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isNotEmpty());
    mockMvc.perform(get("/admin/rooms?language=IT&sort=players,asc")
            .with(itHelper.adminAuthentication()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isNotEmpty());
  }

  @Test
  void listRooms_filteredByRounds_acceptsNumbersAndNames() throws Exception {
    // Arrange
    var user = itHelper.createUser("66666666-6666-6666-6666-666666666666", "rounds@test.com", "Rounds");
    itHelper.createRoom(itHelper.userAuthentication(user), Map.of("language", "IT", "rounds", 5))
        .andExpect(status().isCreated());

    // Act / Assert
    for (var rounds : new String[]{"5", "FIVE"}) {
      mockMvc.perform(get("/admin/rooms").param("rounds", rounds)
              .with(itHelper.adminAuthentication()))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.content").isNotEmpty())
          .andExpect(jsonPath("$.content[*].configuredRounds", everyItem(is(5))));
    }
  }

  @Test
  void listRooms_withInvalidFilterValue_returnsBadRequest() throws Exception {
    for (var query : new String[]{"rounds=7", "language=XX"}) {
      mockMvc.perform(get("/admin/rooms?" + query).with(itHelper.adminAuthentication()))
          .andExpect(status().isBadRequest());
    }
  }
}
