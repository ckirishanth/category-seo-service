package com.krishlab.categoryseo.sitemap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class SitemapPublishLockTest {

  @Test
  void computesDeterministic64BitKeyPerLocale() {
    long de1 = SitemapPublishLock.computeLockKey("de_DE");
    long de2 = SitemapPublishLock.computeLockKey("de_DE");
    long fr = SitemapPublishLock.computeLockKey("fr_FR");

    assertThat(de1).isEqualTo(de2);
    assertThat(de1).isNotEqualTo(fr);
  }

  @Test
  void acquiresRunsAndUnlocksOnSameConnection() throws Exception {
    DataSource dataSource = mock(DataSource.class);
    Connection connection = mock(Connection.class);
    PreparedStatement lockStmt = mock(PreparedStatement.class);
    PreparedStatement unlockStmt = mock(PreparedStatement.class);
    ResultSet lockRs = mock(ResultSet.class);
    ResultSet unlockRs = mock(ResultSet.class);

    when(dataSource.getConnection()).thenReturn(connection);
    when(connection.prepareStatement("SELECT pg_try_advisory_lock(?)")).thenReturn(lockStmt);
    when(connection.prepareStatement("SELECT pg_advisory_unlock(?)")).thenReturn(unlockStmt);
    when(lockStmt.executeQuery()).thenReturn(lockRs);
    when(lockRs.next()).thenReturn(true);
    when(lockRs.getBoolean(1)).thenReturn(true);
    when(unlockStmt.executeQuery()).thenReturn(unlockRs);
    when(unlockRs.next()).thenReturn(true);
    when(unlockRs.getBoolean(1)).thenReturn(true);

    SitemapPublishLock lock = new SitemapPublishLock(dataSource);
    Optional<String> result = lock.tryWithLock("de_DE", () -> "done");

    assertThat(result).contains("done");
    long expectedKey = SitemapPublishLock.computeLockKey("de_DE");
    InOrder order = inOrder(lockStmt, unlockStmt, connection);
    order.verify(lockStmt).setLong(1, expectedKey);
    order.verify(lockStmt).executeQuery();
    order.verify(unlockStmt).setLong(1, expectedKey);
    order.verify(unlockStmt).executeQuery();
    order.verify(connection).close();
  }

  @Test
  void skipsActionAndUnlockWhenLockNotAcquired() throws Exception {
    DataSource dataSource = mock(DataSource.class);
    Connection connection = mock(Connection.class);
    PreparedStatement lockStmt = mock(PreparedStatement.class);
    ResultSet lockRs = mock(ResultSet.class);

    when(dataSource.getConnection()).thenReturn(connection);
    when(connection.prepareStatement("SELECT pg_try_advisory_lock(?)")).thenReturn(lockStmt);
    when(lockStmt.executeQuery()).thenReturn(lockRs);
    when(lockRs.next()).thenReturn(true);
    when(lockRs.getBoolean(1)).thenReturn(false);

    SitemapPublishLock lock = new SitemapPublishLock(dataSource);
    AtomicBoolean executed = new AtomicBoolean(false);
    Optional<String> result =
        lock.tryWithLock(
            "de_DE",
            () -> {
              executed.set(true);
              return "should-not-run";
            });

    assertThat(result).isEmpty();
    assertThat(executed).isFalse();
    verify(connection, never()).prepareStatement("SELECT pg_advisory_unlock(?)");
    verify(connection).close();
  }

  @Test
  void unlocksEvenWhenActionThrowsAndHandlesUnlockFailure() throws Exception {
    DataSource dataSource = mock(DataSource.class);
    Connection connection = mock(Connection.class);
    PreparedStatement lockStmt = mock(PreparedStatement.class);
    PreparedStatement unlockStmt = mock(PreparedStatement.class);
    ResultSet lockRs = mock(ResultSet.class);

    when(dataSource.getConnection()).thenReturn(connection);
    when(connection.prepareStatement("SELECT pg_try_advisory_lock(?)")).thenReturn(lockStmt);
    when(connection.prepareStatement("SELECT pg_advisory_unlock(?)")).thenReturn(unlockStmt);
    when(lockStmt.executeQuery()).thenReturn(lockRs);
    when(lockRs.next()).thenReturn(true);
    when(lockRs.getBoolean(1)).thenReturn(true);
    when(unlockStmt.executeQuery()).thenThrow(new SQLException("unlock failed"));

    SitemapPublishLock lock = new SitemapPublishLock(dataSource);

    assertThatThrownBy(() ->
            lock.tryWithLock(
                "de_DE",
                () -> {
                  throw new IllegalStateException("action failed");
                }))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("action failed");

    verify(unlockStmt).executeQuery();
    verify(connection).close();
  }
}
