package com.dariom.wds.exception;

import java.util.List;

public class RoomLockedException extends RuntimeException {

  public RoomLockedException(String roomId) {
    super("Room <%s> is busy".formatted(roomId));
  }

  public RoomLockedException(List<String> roomIds) {
    super(roomIds.size() == 1 ? "Room <%s> is busy".formatted(roomIds.getFirst())
        : "One or more requested rooms are busy");
  }
}
