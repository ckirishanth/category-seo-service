package com.krishlab.categoryseo.sitemap;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.function.Supplier;
import javax.sql.DataSource;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Coordinates per-locale sitemap publishing across instances using PostgreSQL session-level
 * advisory locks on a dedicated JDBC connection (no open transaction held during S3 I/O).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SitemapPublishLock {

  private static final String LOCK_KEY_PREFIX = "category-seo:sitemap-publish:";
  private static final String TRY_LOCK_SQL = "SELECT pg_try_advisory_lock(?)";
  private static final String UNLOCK_SQL = "SELECT pg_advisory_unlock(?)";

  private final DataSource dataSource;

  /**
   * Executes {@code action} only if the advisory lock for {@code locale} is acquired.
   *
   * @return {@link Optional#empty()} when another worker already holds the lock for {@code locale}.
   */
  public <T> Optional<T> tryWithLock(String locale, Supplier<T> action) {
    long lockKey = computeLockKey(locale);
    try (Connection connection = dataSource.getConnection()) {
      boolean acquired = tryAcquire(connection, lockKey);
      if (!acquired) {
        log.info(
            "Skipping sitemap publish; advisory lock already held for locale={} lockKey={}",
            locale,
            lockKey);
        return Optional.empty();
      }
      try {
        return Optional.ofNullable(action.get());
      } finally {
        releaseQuietly(connection, locale, lockKey);
      }
    } catch (SQLException ex) {
      throw new IllegalStateException(
          "Failed to acquire PostgreSQL advisory lock for locale=" + locale, ex);
    }
  }

  public static long computeLockKey(String locale) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      byte[] hash = digest.digest((LOCK_KEY_PREFIX + locale).getBytes(StandardCharsets.UTF_8));
      return ByteBuffer.wrap(hash, 0, Long.BYTES).getLong();
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 MessageDigest not available", ex);
    }
  }

  private static boolean tryAcquire(Connection connection, long lockKey) throws SQLException {
    try (PreparedStatement stmt = connection.prepareStatement(TRY_LOCK_SQL)) {
      stmt.setLong(1, lockKey);
      try (ResultSet rs = stmt.executeQuery()) {
        return rs.next() && rs.getBoolean(1);
      }
    }
  }

  private static void releaseQuietly(Connection connection, String locale, long lockKey) {
    try (PreparedStatement stmt = connection.prepareStatement(UNLOCK_SQL)) {
      stmt.setLong(1, lockKey);
      try (ResultSet rs = stmt.executeQuery()) {
        boolean unlocked = rs.next() && rs.getBoolean(1);
        if (!unlocked) {
          log.warn(
              "PostgreSQL advisory unlock returned false for locale={} lockKey={}",
              locale,
              lockKey);
        }
      }
    } catch (SQLException ex) {
      log.warn(
          "Failed to release PostgreSQL advisory lock for locale={} lockKey={}",
          locale,
          lockKey,
          ex);
    }
  }
}
