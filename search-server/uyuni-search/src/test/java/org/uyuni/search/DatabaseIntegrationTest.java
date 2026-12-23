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
package org.uyuni.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.uyuni.search.SearchException.Kind;
import org.uyuni.search.config.Settings;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Runs the indexing jobs and searches against a PostgreSQL database with the Uyuni schema (the tables are
 * emptied and filled with a few rows). Enabled by {@code UYUNI_SEARCH_TEST_DB}, the JDBC URL of the database,
 * and optionally {@code UYUNI_SEARCH_TEST_USER} and {@code UYUNI_SEARCH_TEST_PASSWORD}, both default to
 * {@code spacewalk}. The user must be a superuser, to insert rows without their foreign keys.
 *
 * <p>Example: start {@code postgres} in a container, load {@code schema/spacewalk/postgres/main.sql}.
 * The {@code evr_t} type of the server extension may be replaced by a composite type for these tests.
 */
@EnabledIfEnvironmentVariable(named = "UYUNI_SEARCH_TEST_DB", matches = ".+")
class DatabaseIntegrationTest {

    private static final long SESSION_ORG_1 = 7_777_777_777_777L; // larger than 2^31
    private static final long SESSION_ORG_2 = 8_888_888_888_888L;
    private static final long SESSION_UNKNOWN = 123;

    private static final String SEED = """
            INSERT INTO rhnPackageName (id, name) VALUES (9001, 'kernel-default'), (9002, 'vim');
            INSERT INTO rhnPackageEVR (id, version, release, evr, epoch)
                VALUES (9001, '5.14', '1.1', ROW(NULL, '5.14', '1.1', 'rpm')::evr_t, '1'),
                       (9002, '9.0', '2', ROW(NULL, '9.0', '2', 'rpm')::evr_t, NULL);
            INSERT INTO rhnPackageArch (id, label, name, arch_type_id) VALUES (9001, 'x86_64-test', 'x86_64', 1);
            INSERT INTO rhnPackage (id, name_id, evr_id, package_arch_id, package_size, checksum_id, summary,
                                    description)
                VALUES (9101, 9001, 9001, 9001, 1, 1, 'The Linux kernel', 'Kernel image'),
                       (9102, 9002, 9002, 9001, 1, 1, 'Vi improved', 'Text editor');

            INSERT INTO rhnErrata (id, advisory, advisory_type, advisory_name, advisory_rel, product, synopsis,
                                   solution, description, topic, notes)
                VALUES (9201, 'SUSE-SU-2021:1234', 'Security Advisory', 'SUSE-SU-2021:1234', 1, 'SUSE Linux',
                        'Important: kernel update', 'Update the package', 'Fixes a flaw in the kernel',
                        'Kernel topic', 'Reboot needed');

            INSERT INTO rhnServer (id, org_id, digital_server_id, server_arch_id, os, release, secret, name,
                                   hostname, description, running_kernel)
                VALUES (9301, 1, 'ID-9301', 1, 'SLES', '15', 'secret', 'web-01', 'web-01.example.com',
                        'Web server', '5.14.21');
            INSERT INTO rhnServerInfo (server_id, checkin) VALUES (9301, TIMESTAMPTZ '2021-06-01 10:15:30+00');
            INSERT INTO rhnRam (id, server_id, ram, swap) VALUES (9301, 9301, 2048, 1024);
            INSERT INTO rhnCPU (id, server_id, cpu_arch_id, mhz, nrcpu, model, bogomips)
                VALUES (9301, 9301, 1, '2400.4', 4, 'Xeon', '4800.00');
            INSERT INTO rhnServerNetInterface (id, server_id, name, is_primary) VALUES (9301, 9301, 'eth0', 'Y');
            INSERT INTO rhnServerNetAddress4 (interface_id, address) VALUES (9301, '10.0.1.5');

            INSERT INTO rhnDevice (id, server_id, class, description, driver)
                VALUES (9401, 9301, 'NETWORK', 'Intel Ethernet Controller', 'e1000');

            INSERT INTO rhnTagName (id, name) VALUES (9501, 'before-upgrade');
            INSERT INTO rhnTag (id, name_id, org_id) VALUES (9501, 9501, 1);
            INSERT INTO rhnSnapshotTag (snapshot_id, tag_id, server_id) VALUES (9601, 9501, 9301);

            INSERT INTO rhnCustomDataKey (id, org_id, label, description) VALUES (9701, 1, 'location', 'Where');
            INSERT INTO rhnServerCustomDataValue (server_id, key_id, value) VALUES (9301, 9701, 'rack 12');

            INSERT INTO rhnXccdfIdent (id, identsystem_id, identifier) VALUES (9801, 1, 'CVE-2020-1234');

            INSERT INTO web_contact (id, org_id, login, login_uc, password)
                VALUES (9901, 1, 'user1', 'USER1', 'x'), (9902, 2, 'user2', 'USER2', 'x');
            INSERT INTO pxtsessions (id, value, web_user_id, expires)
                VALUES (7777777777777, 'a', 9901, 9999999999), (8888888888888, 'b', 9902, 9999999999);
            INSERT INTO rhnUserServerPerms (user_id, server_id) VALUES (9901, 9301);
            INSERT INTO rhnChannel (id, org_id, channel_arch_id, label, basedir, name, summary, channel_access)
                VALUES (9951, 1, 1, 'test-channel', '/', 'Test channel', 'Test', 'public');
            INSERT INTO rhnTrustedOrgs (org_id, org_trust_id) VALUES (1, 1);
            INSERT INTO rhnChannelPackage (channel_id, package_id) VALUES (9951, 9101), (9951, 9102);
            INSERT INTO rhnChannelErrata (channel_id, errata_id) VALUES (9951, 9201);
            """;

    private static final List<String> TABLES = List.of("rhnChannelErrata", "rhnChannelPackage", "rhnTrustedOrgs",
            "rhnChannel", "rhnUserServerPerms", "pxtsessions", "web_contact", "rhnXccdfIdent",
            "rhnServerCustomDataValue", "rhnCustomDataKey", "rhnSnapshotTag", "rhnTag", "rhnTagName", "rhnDevice",
            "rhnServerNetAddress4", "rhnServerNetInterface", "rhnCPU", "rhnRam", "rhnServerInfo", "rhnServer",
            "rhnErrata", "rhnPackage", "rhnPackageArch", "rhnPackageEVR", "rhnPackageName", "rhnIndexerWork");

    @TempDir
    private Path indexDir;

    private Connection admin;
    private SearchServer server;

    private static String env(String name, String defaultValue) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? defaultValue : value;
    }

    private Settings settings(Path dir) {
        String url = System.getenv("UYUNI_SEARCH_TEST_DB");
        // jdbc:postgresql://host:port/name
        String rest = url.substring("jdbc:postgresql://".length());
        String hostPort = rest.substring(0, rest.indexOf('/'));
        return new Settings(java.util.Map.of())
                .set("db_name", rest.substring(rest.indexOf('/') + 1))
                .set("db_host", hostPort.split(":")[0])
                .set("db_port", hostPort.contains(":") ? hostPort.split(":")[1] : "5432")
                .set("db_user", env("UYUNI_SEARCH_TEST_USER", "spacewalk"))
                .set("db_password", env("UYUNI_SEARCH_TEST_PASSWORD", "spacewalk"))
                .set("search.index_work_dir", dir.toString())
                .set("search.rpc_port", "0");
    }

    private void sql(String sql) throws SQLException {
        try (Statement statement = admin.createStatement()) {
            statement.execute(sql);
        }
    }

    /** Runs without checking foreign keys, as the test data is incomplete on purpose. */
    private void seedSql(String sql) throws SQLException {
        sql("SET session_replication_role = replica");
        try {
            sql(sql);
        }
        finally {
            sql("RESET session_replication_role");
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        admin = DriverManager.getConnection(System.getenv("UYUNI_SEARCH_TEST_DB"),
                env("UYUNI_SEARCH_TEST_USER", "spacewalk"), env("UYUNI_SEARCH_TEST_PASSWORD", "spacewalk"));
        admin.setAutoCommit(true);
        clean();
        seedSql(SEED);
        server = new SearchServer(settings(indexDir));
    }

    @AfterEach
    void tearDown() throws Exception {
        if (server != null) {
            server.close();
        }
        clean();
        admin.close();
    }

    private void clean() throws SQLException {
        seedSql(TABLES.stream().map(table -> "DELETE FROM " + table + ";").collect(Collectors.joining("\n")));
    }

    private List<String> ids(long session, String index, String query) throws SearchException {
        return server.getApi().search(session, index, query, true).stream().map(Hit::getId).sorted().toList();
    }

    @Test
    void allSourceQueriesRunAndEverythingIsIndexed() throws Exception {
        server.getScheduler().runAllNow();

        assertEquals(List.of("9101"), ids(SESSION_ORG_1, "package", "name:(kernel)"));
        assertEquals(List.of("9101"), ids(SESSION_ORG_1, "package", "filename:(kernel-default-5.14-1.1.x86_64-test)"));
        assertEquals(List.of("9101"), ids(SESSION_ORG_1, "package", "epoch:1"));
        assertEquals(List.of("9201"), ids(SESSION_ORG_1, "errata", "(name:(SUSE-SU-2021\\:1234))"));
        assertEquals(List.of("9201"), ids(SESSION_ORG_1, "errata", "(notes:(reboot) product:(zzzzzz))"));
        assertEquals(List.of("9301"), ids(SESSION_ORG_1, "server", "hostname:(web*)"));
        assertEquals(List.of("9301"), ids(SESSION_ORG_1, "server", "ipaddr:(10.0.*)"));
        assertEquals(List.of("9301"), ids(SESSION_ORG_1, "server", "ram:{0 TO 4096}"));
        assertEquals(List.of("9301"), ids(SESSION_ORG_1, "server", "cpuMHz:{2000 TO 9223372036854775807}"));
        assertEquals(List.of("9301"), ids(SESSION_ORG_1, "server", "checkin:[\"197001010000\" TO \"202201010000\"]"));
        assertEquals(List.of("9401"), ids(SESSION_ORG_1, "hwdevice", "description:(ethernet)"));
        assertEquals(List.of("9501"), ids(SESSION_ORG_1, "snapshotTag", "name:(upgrade)"));
        assertEquals("9301", server.getApi().search(SESSION_ORG_1, "snapshotTag", "name:(upgrade)", true).get(0)
                .getExtras().get("serverId"));
        assertEquals("rack 12", server.getApi().search(SESSION_ORG_1, "serverCustomInfo", "value:(rack)", true)
                .get(0).getExtras().get("value"));
        assertEquals(List.of("9801"), ids(SESSION_ORG_1, "xccdfIdent", "identifier:(CVE-2020-1234)"));
    }

    @Test
    void visibilityIsCheckedAgainstTheDatabaseForEverySearch() throws Exception {
        server.getScheduler().runAllNow();

        assertEquals(List.of("9101"), ids(SESSION_ORG_1, "package", "name:(kernel)"));
        assertEquals(List.of(), ids(SESSION_ORG_2, "package", "name:(kernel)"));
        assertEquals(List.of(), ids(SESSION_UNKNOWN, "package", "name:(kernel)"));
        assertEquals(List.of(), ids(SESSION_ORG_2, "errata", "(name:(SUSE-SU-2021\\:1234))"));
        assertEquals(List.of(), ids(SESSION_ORG_2, "server", "hostname:(web*)"));
        assertEquals(List.of(), ids(SESSION_UNKNOWN, "server", "hostname:(web*)"));

        // no reindexing needed when permissions change
        sql("DELETE FROM rhnUserServerPerms");
        assertEquals(List.of(), ids(SESSION_ORG_1, "server", "hostname:(web*)"));
    }

    @Test
    void aLooseSearchFallsBackToNearMatchesWhenTheCompleteMatchesAreNotVisible() throws Exception {
        seedSql("""
                INSERT INTO rhnPackageName (id, name) VALUES (9003, 'zebrafish'), (9004, 'zebrafisch');
                INSERT INTO rhnPackageEVR (id, version, release, evr)
                    VALUES (9003, '1', '1', ROW(NULL, '1', '1', 'rpm')::evr_t),
                           (9004, '2', '1', ROW(NULL, '2', '1', 'rpm')::evr_t);
                INSERT INTO rhnPackage (id, name_id, evr_id, package_arch_id, package_size, checksum_id)
                    VALUES (9103, 9003, 9003, 9001, 1, 9103), (9104, 9004, 9004, 9001, 1, 9104);
                INSERT INTO rhnChannel (id, org_id, channel_arch_id, label, basedir, name, summary, channel_access)
                    VALUES (9952, 2, 1, 'org2-public', '/', 'Org 2 public', 'x', 'public');
                INSERT INTO rhnTrustedOrgs (org_id, org_trust_id) VALUES (2, 2);
                INSERT INTO rhnChannelPackage (channel_id, package_id) VALUES (9952, 9103), (9951, 9104);
                """);
        server.getScheduler().runAllNow();

        List<String> org1 = server.getApi().search(SESSION_ORG_1, "package", "name:(zebrafish)", false).stream()
                .map(Hit::getName).toList();
        List<String> org2 = server.getApi().search(SESSION_ORG_2, "package", "name:(zebrafish)", false).stream()
                .map(Hit::getName).toList();
        // org 2 sees the package that matches completely, and only that
        assertEquals(List.of("zebrafish"), org2);
        // org 1 cannot see it, so it gets the near match instead of nothing
        assertTrue(org1.contains("zebrafisch"), org1.toString());
        assertFalse(org1.contains("zebrafish"), org1.toString());
    }

    @Test
    void nearMatchesAreCutRelativeToTheBestOneTheUserCanSee() throws Exception {
        // Twelve near matches that only org 2 can see score far above the one that org 1 can see. Cut before the
        // visibility check, the user of org 1 would get nothing.
        seedSql("""
                INSERT INTO rhnPackageName (id, name)
                    SELECT 9100 + g, 'abcdefghi' || g FROM generate_series(1, 12) g;
                INSERT INTO rhnPackageName (id, name) VALUES (9200, 'abcdexyzij');
                INSERT INTO rhnPackageEVR (id, version, release, evr)
                    SELECT 9100 + g, g::text, '1', ROW(NULL, g::text, '1', 'rpm')::evr_t
                      FROM generate_series(1, 13) g;
                INSERT INTO rhnPackage (id, name_id, evr_id, package_arch_id, package_size, checksum_id)
                    SELECT 9300 + g, 9100 + g, 9100 + g, 9001, 1, 9300 + g FROM generate_series(1, 12) g;
                INSERT INTO rhnPackage (id, name_id, evr_id, package_arch_id, package_size, checksum_id)
                    VALUES (9313, 9200, 9113, 9001, 1, 9313);
                INSERT INTO rhnChannel (id, org_id, channel_arch_id, label, basedir, name, summary, channel_access)
                    VALUES (9952, 2, 1, 'org2-public', '/', 'Org 2 public', 'x', 'public');
                INSERT INTO rhnTrustedOrgs (org_id, org_trust_id) VALUES (2, 2);
                INSERT INTO rhnChannelPackage (channel_id, package_id)
                    SELECT 9952, 9300 + g FROM generate_series(1, 12) g;
                INSERT INTO rhnChannelPackage (channel_id, package_id) VALUES (9951, 9313);
                """);
        server.getScheduler().runAllNow();

        List<String> org1 = server.getApi().search(SESSION_ORG_1, "package", "name:(abcdefghij)", false).stream()
                .map(Hit::getName).toList();
        assertEquals(List.of("abcdexyzij"), org1);
        assertEquals(12, server.getApi().search(SESSION_ORG_2, "package", "name:(abcdefghij)", false).size());
    }

    @Test
    void visibilityFailsClosedWhenTheDatabaseFails() throws Exception {
        server.getScheduler().runAllNow();
        sql("ALTER TABLE rhnUserServerPerms RENAME TO rhnUserServerPerms_away");
        try {
            SearchException e = assertThrows(SearchException.class,
                    () -> server.getApi().search(SESSION_ORG_1, "server", "hostname:(web*)", true));
            assertEquals(Kind.DATABASE, e.getKind());
        }
        finally {
            sql("ALTER TABLE rhnUserServerPerms_away RENAME TO rhnUserServerPerms");
        }
    }

    @Test
    void changedRowsAreIndexedAgainAndDeletedRowsDisappear() throws Exception {
        server.getScheduler().runAllNow();

        // D2/D3: edits are picked up. The modified columns are set by triggers.
        sql("UPDATE rhnPackage SET summary = 'A completely different summary' WHERE id = 9101");
        sql("UPDATE rhnErrata SET synopsis = 'Moderate: renamed synopsis' WHERE id = 9201");
        sql("UPDATE rhnServer SET name = 'renamed-host' WHERE id = 9301");
        sql("UPDATE rhnCustomDataKey SET label = 'place' WHERE id = 9701");
        sql("UPDATE rhnServerCustomDataValue SET value = 'rack 99' WHERE server_id = 9301");
        server.getScheduler().runAllNow();
        assertEquals(List.of("9101"), ids(SESSION_ORG_1, "package", "summary:(different)"));
        assertEquals(List.of("9201"), ids(SESSION_ORG_1, "errata", "(synopsis:(renamed))"));
        assertEquals(List.of("9301"), ids(SESSION_ORG_1, "server", "name:(renamed-host)"));
        assertEquals("rack 99", server.getApi().search(SESSION_ORG_1, "serverCustomInfo", "value:(99)", true)
                .get(0).getExtras().get("value"));
        // the old content is gone
        assertEquals(List.of(), ids(SESSION_ORG_1, "package", "summary:(Linux)"));

        // deleted rows are removed from the index, new rows are added
        seedSql("""
                DELETE FROM rhnChannelPackage WHERE package_id = 9102;
                DELETE FROM rhnPackage WHERE id = 9102;
                DELETE FROM rhnDevice;
                DELETE FROM rhnSnapshotTag;
                DELETE FROM rhnServerCustomDataValue;
                DELETE FROM rhnXccdfIdent;
                INSERT INTO rhnXccdfIdent (id, identsystem_id, identifier) VALUES (9802, 1, 'CVE-2021-9999');
                """);
        server.getScheduler().runAllNow();
        assertEquals(List.of(), ids(SESSION_ORG_1, "package", "name:(vim)"));
        assertEquals(List.of(), ids(SESSION_ORG_1, "hwdevice", "description:(ethernet)"));
        assertEquals(List.of(), ids(SESSION_ORG_1, "snapshotTag", "name:(upgrade)"));
        assertEquals(List.of(), ids(SESSION_ORG_1, "serverCustomInfo", "value:(rack)"));
        assertEquals(List.of("9802"), ids(SESSION_ORG_1, "xccdfIdent", "identifier:(CVE-2021-9999)"));
        assertEquals(List.of(), ids(SESSION_ORG_1, "xccdfIdent", "identifier:(CVE-2020-1234)"));
        assertEquals(1, server.getStores().get("package").documentCount());
    }

    @Test
    void aSecondRunWithoutChangesWritesNothingAndKeepsTheCheckpoint() throws Exception {
        server.getScheduler().runAllNow();
        int documents = server.getStores().get("package").documentCount();
        long checkpoint = checkpointId("uyuni-search/package");
        assertEquals(9102, checkpoint);

        server.getScheduler().runAllNow();
        assertEquals(documents, server.getStores().get("package").documentCount());
        assertEquals(9102, checkpointId("uyuni-search/package"));
        // Never indexed twice
        assertEquals(1, server.getApi().search(SESSION_ORG_1, "package", "name:(kernel)", true).size());
    }

    @Test
    void aLostIndexIsRebuiltFromTheDatabaseDespiteTheCheckpoint() throws Exception {
        server.getScheduler().runAllNow();
        server.close();
        server = null;
        assertEquals(9102, checkpointId("uyuni-search/package"));

        Path freshDir = indexDir.resolve("fresh");
        try (SearchServer fresh = new SearchServer(settings(freshDir))) {
            fresh.getScheduler().runAllNow();
            assertEquals(2, fresh.getStores().get("package").documentCount());
            assertEquals(1, fresh.getStores().get("server").documentCount());
        }
    }

    @Test
    void theCheckpointsOfTheOldServerAreNeitherUsedNorChanged() throws Exception {
        // rhn-search says that everything is indexed. uyuni-search has its own rows and must index anyway.
        sql("INSERT INTO rhnIndexerWork (object_type, last_id) VALUES ('package', 999999999), ('errata', 999999999)");
        server.getScheduler().runAllNow();

        assertEquals(2, server.getStores().get("package").documentCount());
        assertEquals(1, server.getStores().get("errata").documentCount());
        assertEquals(999999999L, checkpointId("package"));
        assertEquals(999999999L, checkpointId("errata"));
        assertEquals(9102, checkpointId("uyuni-search/package"));

        // and a clean index of uyuni-search does not remove the checkpoints of the old one
        server.close();
        server = null;
        SearchServer.cleanIndexes(settings(indexDir));
        assertEquals(999999999L, checkpointId("package"));
    }

    @Test
    void theIndexSurvivesARestart() throws Exception {
        server.getScheduler().runAllNow();
        server.close();
        server = new SearchServer(settings(indexDir));
        assertEquals(List.of("9101"), ids(SESSION_ORG_1, "package", "name:(kernel)"));
    }

    @Test
    void databaseSearchesRunAgainstTheRealSchema() throws Exception {
        // The channel is not available to the org of the session through rhnAvailableChannels in this
        // minimal data set, so the lists are empty. What matters is that the SQL is valid.
        assertEquals(List.of(), server.getApi().databaseSearch(SESSION_ORG_1, "listErrataByCVE:(%cve-2020%)"));
        assertEquals(List.of(), server.getApi().databaseSearch(SESSION_ORG_1,
                "listErrataByIssueDateRange:(2020-01-01 00:00:00, 2022-01-01 00:00:00)"));
        assertEquals(Kind.QUERY, assertThrows(SearchException.class,
                () -> server.getApi().databaseSearch(SESSION_ORG_1, "listErrataByCVE:(%x%")).getKind());
        assertEquals(Kind.QUERY, assertThrows(SearchException.class,
                () -> server.getApi().databaseSearch(SESSION_ORG_1, "nothing")).getKind());
    }

    @Test
    void updateIndexAcceptsTaskNamesOnly() {
        assertTrue(server.getApi().updateIndex("packages"));
        assertTrue(server.getApi().updateIndex("snapshotTag"));
        assertFalse(server.getApi().updateIndex("package"));
        assertFalse(server.getApi().updateIndex("unknown"));
    }

    @Test
    void theServerAnswersXmlRpcOverHttp() throws Exception {
        server.start();
        server.getScheduler().runAllNow();
        String call = """
                <?xml version="1.0"?><methodCall><methodName>index.search</methodName><params>
                <param><value><string>%d</string></value></param>
                <param><value><string>package</string></value></param>
                <param><value><string>name:(kernel)</string></value></param>
                <param><value><boolean>1</boolean></value></param></params></methodCall>
                """.formatted(SESSION_ORG_1);
        HttpResponse<String> response = HttpClient.newHttpClient().send(HttpRequest
                .newBuilder(URI.create("http://127.0.0.1:" + server.getPort() + "/RPC2"))
                .POST(HttpRequest.BodyPublishers.ofString(call)).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("<name>id</name><value><string>9101</string>"), response.body());
        assertTrue(response.body().contains("<name>name</name><value><string>kernel-default</string>"),
                response.body());

        HttpResponse<String> health = HttpClient.newHttpClient().send(HttpRequest
                .newBuilder(URI.create("http://127.0.0.1:" + server.getPort() + "/healthz")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertTrue(health.body().contains("\"package\":{\"documents\":2"), health.body());
    }

    private long checkpointId(String objectType) throws SQLException {
        try (Statement statement = admin.createStatement();
             var rs = statement.executeQuery("SELECT last_id FROM rhnIndexerWork WHERE object_type = '" +
                     objectType + "'")) {
            assertTrue(rs.next(), "no checkpoint for " + objectType);
            return rs.getLong(1);
        }
    }
}
