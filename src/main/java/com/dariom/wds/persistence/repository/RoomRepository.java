package com.dariom.wds.persistence.repository;

import static jakarta.persistence.LockModeType.PESSIMISTIC_WRITE;

import com.dariom.wds.exception.RoomNotFoundException;
import com.dariom.wds.persistence.entity.RoomEntity;
import com.dariom.wds.persistence.repository.jpa.RoomJpaRepository;
import jakarta.persistence.EntityManager;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.Session;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;

@Repository
@Slf4j
@RequiredArgsConstructor
public class RoomRepository {

  private final RoomJpaRepository roomJpaRepository;
  private final EntityManager entityManager;

  public RoomEntity findWithPlayersById(String id) {
    return roomJpaRepository.findWithPlayersById(id)
        .orElseThrow(() -> new RoomNotFoundException(id));
  }

  public List<RoomEntity> findWithPlayersByPlayerId(String playerId) {
    return roomJpaRepository.findWithPlayersByPlayerId(playerId);
  }

  public List<RoomEntity> findWithPlayersByIds(List<String> roomIds) {
    return roomJpaRepository.findWithPlayersByIds(roomIds);
  }

  public Page<RoomEntity> findAll(Specification<RoomEntity> spec, Pageable pageable) {
    return roomJpaRepository.findAll(spec, pageable);
  }

  public RoomEntity findWithPlayersByIdForUpdate(String id, Duration lockTimeout) {
    return findWithPlayersByIdForUpdateOptional(id, lockTimeout)
        .orElseThrow(() -> new RoomNotFoundException(id));
  }

  public List<RoomEntity> findByIdsForUpdate(List<String> ids, Duration lockTimeout) {
    configureLockTimeout(lockTimeout);
    return entityManager
        .createQuery("select r from RoomEntity r where r.id in :ids order by r.id",
            RoomEntity.class)
        .setParameter("ids", ids)
        .setLockMode(PESSIMISTIC_WRITE)
        .getResultList();
  }

  public RoomEntity save(RoomEntity room) {
    return roomJpaRepository.save(room);
  }

  public long deleteInactive(Instant cutoff) {
    return roomJpaRepository.deleteInactive(cutoff);
  }

  public int deleteByIds(List<String> roomIds) {
    return roomJpaRepository.deleteByIds(roomIds);
  }

  private Optional<RoomEntity> findWithPlayersByIdForUpdateOptional(String id,
      Duration lockTimeout) {
    configureLockTimeout(lockTimeout);

    var query = entityManager
        .createQuery("select r from RoomEntity r where r.id = :id", RoomEntity.class)
        .setParameter("id", id)
        .setLockMode(PESSIMISTIC_WRITE);

    var room = query.getResultList().stream().findFirst();

    // Load players after the lock has been acquired to avoid Hibernate follow-on locking
    room.ifPresent(r -> r.getRoomPlayers().size());

    return room;
  }

  private void configureLockTimeout(Duration lockTimeout) {
    if (lockTimeout == null) {
      return;
    }

    var timeoutMs = lockTimeout.toMillis();
    if (timeoutMs <= 0) {
      return;
    }

    entityManager.unwrap(Session.class).doWork(connection -> {
      try (var statement = connection.createStatement()) {
        statement.execute("set local lock_timeout = %d".formatted(timeoutMs));
      } catch (SQLException ignored) {
        // Best-effort: some DBs (e.g. H2) don't support Postgres lock_timeout
        log.warn("Failed to set local lock_timeout, ignoring it");
      }
    });
  }
}
