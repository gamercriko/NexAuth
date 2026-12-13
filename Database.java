package com.nexauth;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** SQLite storage. All access happens on one dedicated thread, never on the main server thread. */
public final class Database {

    public record Account(UUID uuid, String username, String hash) { }

    private final File file;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "NexAuth-DB");
        t.setDaemon(true);
        return t;
    });
    private Connection connection;

    public Database(File file) {
        this.file = file;
    }

    public void init() throws Exception {
        Class.forName("org.sqlite.JDBC");
        File parent = file.getAbsoluteFile().getParentFile();
        if (parent != null) parent.mkdirs();
        executor.submit((Callable<Void>) () -> {
            connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
            try (Statement st = connection.createStatement()) {
                st.execute("PRAGMA journal_mode=WAL");
                st.execute("CREATE TABLE IF NOT EXISTS accounts ("
                        + "uuid TEXT PRIMARY KEY NOT NULL,"
                        + "username TEXT NOT NULL,"
                        + "username_lower TEXT NOT NULL,"
                        + "password_hash TEXT NOT NULL,"
                        + "registered_at INTEGER NOT NULL,"
                        + "last_login INTEGER NOT NULL)");
                st.execute("CREATE INDEX IF NOT EXISTS idx_accounts_name ON accounts (username_lower)");
            }
            return null;
        }).get();
    }

    private <T> CompletableFuture<T> call(Callable<T> task) {
        CompletableFuture<T> future = new CompletableFuture<>();
        try {
            executor.execute(() -> {
                try {
                    future.complete(task.call());
                } catch (Throwable t) {
                    future.completeExceptionally(t);
                }
            });
        } catch (RuntimeException ex) {
            future.completeExceptionally(ex);
        }
        return future;
    }

    public CompletableFuture<Optional<Account>> findByUuid(UUID uuid) {
        return call(() -> query("SELECT uuid, username, password_hash FROM accounts WHERE uuid = ?", uuid.toString()));
    }

    public CompletableFuture<Optional<Account>> findByLowerName(String lowerName) {
        return call(() -> query("SELECT uuid, username, password_hash FROM accounts WHERE username_lower = ? LIMIT 1", lowerName));
    }

    private Optional<Account> query(String sql, String param) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, param);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(new Account(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getString(3)));
                }
                return Optional.empty();
            }
        }
    }

    /** Returns false if the UUID or the (case-insensitive) name is already registered. */
    public CompletableFuture<Boolean> insert(UUID uuid, String name, String hash) {
        return call(() -> {
            String lower = name.toLowerCase(Locale.ROOT);
            try (PreparedStatement check = connection.prepareStatement(
                    "SELECT 1 FROM accounts WHERE username_lower = ? AND uuid <> ? LIMIT 1")) {
                check.setString(1, lower);
                check.setString(2, uuid.toString());
                try (ResultSet rs = check.executeQuery()) {
                    if (rs.next()) return Boolean.FALSE;
                }
            }
            long now = System.currentTimeMillis();
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT OR IGNORE INTO accounts (uuid, username, username_lower, password_hash, registered_at, last_login) "
                            + "VALUES (?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, uuid.toString());
                ps.setString(2, name);
                ps.setString(3, lower);
                ps.setString(4, hash);
                ps.setLong(5, now);
                ps.setLong(6, now);
                return Boolean.valueOf(ps.executeUpdate() == 1);
            }
        });
    }

    public CompletableFuture<Void> touchLogin(UUID uuid, String name) {
        return call(() -> {
            try (PreparedStatement ps = connection.prepareStatement(
                    "UPDATE accounts SET last_login = ?, username = ?, username_lower = ? WHERE uuid = ?")) {
                ps.setLong(1, System.currentTimeMillis());
                ps.setString(2, name);
                ps.setString(3, name.toLowerCase(Locale.ROOT));
                ps.setString(4, uuid.toString());
                ps.executeUpdate();
            }
            return null;
        });
    }

    public void close() {
        try {
            executor.submit(() -> {
                try {
                    if (connection != null) connection.close();
                } catch (SQLException ignored) {
                    // closing anyway
                }
            }).get(5, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // executor already stopped or timed out
        }
        executor.shutdown();
    }
}
