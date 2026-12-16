/*
 * Copyright (c) 2026 SUSE LLC
 *
 * This software is licensed to you under the GNU General Public License,
 * version 2 (GPLv2). There is NO WARRANTY for this software, express or
 * implied, including the implied warranties of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. You should have received a copy of GPLv2
 * along with this software; if not, see
 * http://www.gnu.org/licenses/old-licenses/gpl-2.0.txt.
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */
package org.uyuni.search.db;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Plain JDBC access with a small bounded connection pool. The database may be unavailable at start,
 * connections are opened on demand.
 */
public class Database implements AutoCloseable {

    /** Binds statement parameters. */
    @FunctionalInterface
    public interface Binder {
        /**
         * @param ps the statement
         * @throws SQLException on database errors
         */
        void bind(PreparedStatement ps) throws SQLException;
    }

    /** Receives the rows of a streamed query. */
    @FunctionalInterface
    public interface RowConsumer {
        /**
         * @param row the current row
         * @throws Exception to abort the query
         */
        void accept(Row row) throws Exception;
    }

    private static final long BORROW_TIMEOUT_SECONDS = 30;
    private static final int FETCH_SIZE = 1000;
    private static final Binder NO_PARAMS = ps -> { };

    private final String url;
    private final Properties credentials = new Properties();
    private final Semaphore permits;
    private final Deque<Connection> idle = new ArrayDeque<>();

    /**
     * @param urlIn JDBC url
     * @param user the database user
     * @param password the password
     * @param maxPoolSize maximum number of open connections
     */
    public Database(String urlIn, String user, String password, int maxPoolSize) {
        this.url = urlIn;
        if (user != null) {
            credentials.setProperty("user", user);
        }
        if (password != null) {
            credentials.setProperty("password", password);
        }
        credentials.setProperty("ApplicationName", "uyuni-search");
        this.permits = new Semaphore(maxPoolSize);
    }

    /**
     * Borrows a connection. Closing it returns it to the pool.
     * @return the connection, in auto-commit mode
     * @throws SQLException if no connection is available
     */
    public Connection connection() throws SQLException {
        try {
            if (!permits.tryAcquire(BORROW_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new SQLException("Timeout waiting for a database connection");
            }
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SQLException("Interrupted while waiting for a database connection", e);
        }
        try {
            return lease(openOrReuse());
        }
        catch (SQLException | RuntimeException e) {
            permits.release();
            throw e;
        }
    }

    private Connection openOrReuse() throws SQLException {
        while (true) {
            Connection candidate;
            synchronized (idle) {
                candidate = idle.pollFirst();
            }
            if (candidate == null) {
                return DriverManager.getConnection(url, credentials);
            }
            if (candidate.isValid(2)) {
                return candidate;
            }
            closeQuietly(candidate);
        }
    }

    private Connection lease(Connection real) {
        boolean[] released = {false};
        return (Connection) Proxy.newProxyInstance(Database.class.getClassLoader(), new Class<?>[] {Connection.class},
                (proxy, method, args) -> {
                    if ("close".equals(method.getName())) {
                        if (!released[0]) {
                            released[0] = true;
                            giveBack(real);
                        }
                        return null;
                    }
                    try {
                        return method.invoke(real, args);
                    }
                    catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    private void giveBack(Connection real) {
        try {
            if (!real.isClosed() && !real.getAutoCommit()) {
                real.rollback();
                real.setAutoCommit(true);
            }
            synchronized (idle) {
                idle.addFirst(real);
            }
        }
        catch (SQLException e) {
            closeQuietly(real);
        }
        finally {
            permits.release();
        }
    }

    /**
     * Runs a query and collects all rows.
     * @param sql the SQL
     * @param binder parameter binding
     * @return the rows
     * @throws SQLException on database errors
     */
    public List<Row> query(String sql, Binder binder) throws SQLException {
        List<Row> rows = new ArrayList<>();
        try (Connection c = connection(); PreparedStatement ps = c.prepareStatement(sql)) {
            binder.bind(ps);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(Row.of(rs));
                }
            }
        }
        return rows;
    }

    /**
     * Runs a query without parameters.
     * @param sql the SQL
     * @return the rows
     * @throws SQLException on database errors
     */
    public List<Row> query(String sql) throws SQLException {
        return query(sql, NO_PARAMS);
    }

    /**
     * Runs a query and hands the rows to the consumer one at a time, using a cursor so that large tables
     * are not held in memory.
     * @param sql the SQL
     * @param binder parameter binding
     * @param consumer receives each row
     * @throws Exception when the query or the consumer fails
     */
    public void stream(String sql, Binder binder, RowConsumer consumer) throws Exception {
        try (Connection c = connection()) {
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setFetchSize(FETCH_SIZE);
                binder.bind(ps);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        consumer.accept(Row.of(rs));
                    }
                }
            }
        }
    }

    /**
     * Runs an update.
     * @param sql the SQL
     * @param binder parameter binding
     * @return the number of affected rows
     * @throws SQLException on database errors
     */
    public int update(String sql, Binder binder) throws SQLException {
        try (Connection c = connection(); PreparedStatement ps = c.prepareStatement(sql)) {
            binder.bind(ps);
            return ps.executeUpdate();
        }
    }

    /**
     * @return the current time of the database server
     * @throws SQLException on database errors
     */
    public Instant now() throws SQLException {
        return query("SELECT now() AS now").get(0).instant("now");
    }

    @Override
    public void close() {
        synchronized (idle) {
            idle.forEach(Database::closeQuietly);
            idle.clear();
        }
    }

    private static void closeQuietly(Connection c) {
        try {
            c.close();
        }
        catch (SQLException e) {
            // nothing useful to do
        }
    }
}
