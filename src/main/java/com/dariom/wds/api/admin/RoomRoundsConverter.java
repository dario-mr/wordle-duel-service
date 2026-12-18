package com.dariom.wds.api.admin;

import com.dariom.wds.domain.RoomRounds;
import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;

/** Accepts the JSON values (5, 10) in query parameters, along with the enum names. */
@Component
class RoomRoundsConverter implements Converter<String, RoomRounds> {

  @Override
  public RoomRounds convert(String source) {
    return switch (source.trim()) {
      case "" -> null;
      case "5", "FIVE" -> RoomRounds.FIVE;
      case "10", "TEN" -> RoomRounds.TEN;
      case "ENDLESS" -> RoomRounds.ENDLESS;
      default -> throw new IllegalArgumentException("rounds must be 5, 10, or ENDLESS");
    };
  }
}
