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
package org.uyuni.search.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * Configuration in {@code rhn.conf} syntax ({@code key = value}).
 *
 * <p>Precedence, highest first: environment variable (key in upper case, every character that is not a letter
 * or digit replaced by {@code _}, e.g. {@code SEARCH_RPC_PORT}, {@code DB_HOST}), {@code /etc/rhn/rhn.conf}, the
 * defaults file {@code uyuni_search.conf}, built-in defaults. Not {@code rhn_search.conf}: that is the file of the old
 * search server, with its own keys (index directory, thresholds, handlers), and it may be installed next to this one.
 */
public final class Settings {

    /** Name of the defaults file, in {@code /usr/share/rhn/config-defaults}. */
    static final String DEFAULTS_FILE = "uyuni_search.conf";

    private static final Set<String> TRUE_VALUES = Set.of("1", "y", "true", "yes", "on");

    private final Properties values = new Properties();
    private final Map<String, String> environment;

    /**
     * @param environmentIn the process environment (injectable for tests)
     */
    public Settings(Map<String, String> environmentIn) {
        this.environment = environmentIn;
    }

    /**
     * Loads defaults file, rhn.conf and the optional file named by {@code UYUNI_SEARCH_CONFIG}.
     * Directories can be overridden by the system properties {@code rhn.config.dir} and {@code search.config.dir}.
     *
     * @return the loaded settings
     */
    public static Settings load() {
        Settings settings = new Settings(System.getenv());
        String rhnDir = System.getProperty("rhn.config.dir", "/etc/rhn");
        String defaultsDir = System.getProperty("search.config.dir", "/usr/share/rhn/config-defaults");
        settings.loadFile(Path.of(defaultsDir, DEFAULTS_FILE));
        settings.loadFile(Path.of(rhnDir, "rhn.conf"));
        String extra = System.getenv("UYUNI_SEARCH_CONFIG");
        if (extra != null && !extra.isBlank()) {
            settings.loadFile(Path.of(extra));
        }
        return settings;
    }

    /**
     * Loads one config file, a missing file is ignored.
     * @param file the file
     */
    public void loadFile(Path file) {
        if (!Files.isReadable(file)) {
            return;
        }
        try (InputStream in = Files.newInputStream(file)) {
            values.load(in);
        }
        catch (IOException e) {
            throw new IllegalStateException("Cannot read " + file, e);
        }
    }

    /**
     * Sets a value, mainly for tests.
     * @param key the key
     * @param value the value
     * @return this
     */
    public Settings set(String key, String value) {
        values.setProperty(key, value);
        return this;
    }

    /**
     * @param key the key
     * @param defaultValue value if the key is not set or empty
     * @return the trimmed value
     */
    public String getString(String key, String defaultValue) {
        String value = environment.get(envName(key));
        if (value == null || value.isBlank()) {
            value = values.getProperty(key);
        }
        return value == null || value.isBlank() ? defaultValue : value.trim();
    }

    /**
     * @param key the key
     * @return the value or null
     */
    public String getString(String key) {
        return getString(key, null);
    }

    /**
     * @param key the key
     * @param defaultValue the default
     * @return the value as int
     */
    public int getInt(String key, int defaultValue) {
        String value = getString(key);
        return value == null ? defaultValue : Integer.parseInt(value);
    }

    /**
     * @param key the key
     * @param defaultValue the default
     * @return the value as long
     */
    public long getLong(String key, long defaultValue) {
        String value = getString(key);
        return value == null ? defaultValue : Long.parseLong(value);
    }

    /**
     * @param key the key
     * @param defaultValue the default
     * @return the value as double
     */
    public double getDouble(String key, double defaultValue) {
        String value = getString(key);
        return value == null ? defaultValue : Double.parseDouble(value);
    }

    /**
     * @param key the key
     * @return true for 1, y, true, yes, on (case insensitive)
     */
    public boolean getBoolean(String key) {
        String value = getString(key);
        return value != null && TRUE_VALUES.contains(value.toLowerCase());
    }

    private static String envName(String key) {
        return key.toUpperCase().replaceAll("[^A-Z0-9]", "_");
    }

    /**
     * Builds the JDBC URL from the {@code db_*} settings, like {@code ConfigDefaults} of the Java server.
     * @return the JDBC URL
     */
    public String jdbcUrl() {
        String backend = getString("db_backend", "postgresql");
        if (!"postgresql".equalsIgnoreCase(backend)) {
            throw new IllegalStateException("Unknown db backend " + backend + ", expecting postgresql");
        }
        String name = getString("db_name");
        if (name == null) {
            throw new IllegalStateException("db_name is not configured");
        }
        String host = getString("db_host");
        String port = getString("db_port");
        StringBuilder url = new StringBuilder(getString("hibernate.connection.driver_proto", "jdbc:postgresql"))
                .append(':');
        if (host != null) {
            url.append("//").append(host);
            if (port != null) {
                url.append(':').append(port);
            }
            url.append('/');
        }
        url.append(name);
        if (!"localhost".equals(host) && getBoolean("db_ssl_enabled")) {
            url.append("?ssl=true&sslrootcert=").append(getString("db_sslrootcert", ""))
               .append("&sslmode=").append(getString("db_sslmode", "verify-full"));
        }
        else {
            url.append("?ssl=false&sslmode=disable");
        }
        return url.toString();
    }
}
