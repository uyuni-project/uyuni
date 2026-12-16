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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.uyuni.search.SearchServer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

class SettingsTest {

    @TempDir
    private Path dir;

    private String oldRhnDir;
    private String oldSearchDir;

    @BeforeEach
    void setUp() {
        oldRhnDir = System.getProperty("rhn.config.dir");
        oldSearchDir = System.getProperty("search.config.dir");
    }

    @AfterEach
    void tearDown() {
        restore("rhn.config.dir", oldRhnDir);
        restore("search.config.dir", oldSearchDir);
    }

    private static void restore(String key, String value) {
        if (value == null) {
            System.clearProperty(key);
        }
        else {
            System.setProperty(key, value);
        }
    }

    @Test
    void theDefaultsFileOfTheOldServerIsNotReadBecauseItNamesItsIndexDirectory() throws IOException {
        Path defaults = Files.createDirectories(dir.resolve("defaults"));
        Path rhn = Files.createDirectories(dir.resolve("rhn"));
        // as in the package spacewalk-search, installed on the same system
        Files.writeString(defaults.resolve("rhn_search.conf"),
                "search.index_work_dir=/var/lib/rhn/search/indexes\nsearch.rpc_port=2828\n");
        Files.writeString(defaults.resolve("uyuni_search.conf"), "search.rpc_port=2830\n");
        Files.writeString(rhn.resolve("rhn.conf"), "db_name = susemanager\n");
        System.setProperty("search.config.dir", defaults.toString());
        System.setProperty("rhn.config.dir", rhn.toString());

        Settings settings = Settings.load();

        assertEquals("2830", settings.getString("search.rpc_port"));
        assertNull(settings.getString("search.index_work_dir"));
        assertEquals("susemanager", settings.getString("db_name"));
    }

    @Test
    void theShippedDefaultsFileUsesAnotherDirectoryThanTheOldServer() {
        Settings settings = new Settings(Map.of());
        settings.loadFile(Path.of("src/main/dist", Settings.DEFAULTS_FILE));

        assertEquals("127.0.0.1", settings.getString("search.rpc_address"));
        // the port of the old search server, which uyuni-search replaces
        assertEquals("2828", settings.getString("search.rpc_port"));
        assertEquals("/var/lib/rhn/uyuni-search/indexes", settings.getString("search.index_work_dir"));
    }

    @Test
    void theDefaultIndexDirectoryIsNotTheOneOfTheOldServer() {
        assertEquals(Path.of("/var/lib/rhn/uyuni-search/indexes"),
                SearchServer.indexDirectory(new Settings(Map.of())));
    }
}
