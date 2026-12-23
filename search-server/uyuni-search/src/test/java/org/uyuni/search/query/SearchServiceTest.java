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
package org.uyuni.search.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.uyuni.search.Hit;
import org.uyuni.search.SearchException;
import org.uyuni.search.SearchException.Kind;
import org.uyuni.search.config.Settings;
import org.uyuni.search.db.Row;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

class SearchServiceTest {

    @TempDir
    private Path dir;

    private SearchFixture fixture;

    @BeforeEach
    void setUp() throws IOException {
        fixture = new SearchFixture(dir);
        fixture.addPackage(1, "kernel-default", "5.14", "1.1", "x86_64", "The Linux kernel");
        fixture.addPackage(2, "kernel-source", "5.14", "1.1", "noarch", "Kernel sources");
        fixture.addPackage(3, "vim", "9.0", "2", "x86_64", "Vi improved");
        fixture.addErrata(10, "RHSA-2020:1234", "Important: kernel security update", "Fixes a flaw in the kernel",
                "Reboot needed");
        fixture.addErrata(11, "SUSE-2021-4321", "Moderate: vim update", "Fixes a crash in vim", "Restart editors");
        fixture.addServer(100, "Web-Server-01", "web-01.example.com", "10.0.1.5", 2048,
                Instant.parse("2021-06-01T10:15:30Z"), "uuid-web");
        fixture.addServer(101, "db-server", "db.example.com", "192.168.0.7", 16384,
                Instant.parse("2019-01-01T00:00:00Z"), "uuid-db");
    }

    @AfterEach
    void tearDown() throws IOException {
        fixture.close();
    }

    private List<String> ids(String index, String query, boolean fine) throws SearchException {
        return fixture.service().search(index, query, fine).stream().map(Hit::getId).toList();
    }

    @Test
    void packagesOfAnArchitectureAreFoundByName() throws SearchException {
        String query = "(name:(kernel)^2 summary:(kernel) filename:(kernel)) AND (arch:x86_64 arch:noarch )";
        assertEquals(List.of("1", "2"), ids("package", query, true).stream().sorted().toList());
        // forgiving mode also returns weak matches on single characters, but ranks the real ones first
        List<String> forgiving = ids("package", query, false);
        assertEquals(List.of("1", "2"), forgiving.subList(0, 2).stream().sorted().toList());
    }

    @Test
    void anyFragmentOfAWordMatchesWhenFineGrained() throws SearchException {
        assertEquals(List.of("1", "2"), ids("package", "name:(erne)", true).stream().sorted().toList());
    }

    @Test
    void theBestMatchComesFirst() throws SearchException {
        List<Hit> hits = fixture.service().search("package", "name:(vim)", false);
        assertEquals("3", hits.get(0).getId());
        assertEquals(0, hits.get(0).getRank());
        assertEquals("vim", hits.get(0).getName());
        assertEquals("name", hits.get(0).getMatchingField());
        assertEquals("vim", hits.get(0).getMatchingFieldValue());
        for (int i = 1; i < hits.size(); i++) {
            assertTrue(hits.get(i - 1).getScore() >= hits.get(i).getScore());
        }
    }

    @Test
    void severalWordsAreAlternativesAlsoWhenFineGrained() throws SearchException {
        assertEquals(List.of("1", "2", "3"), ids("package", "name:(vim kernel)", true).stream().sorted().toList());
        assertEquals(List.of("3"), ids("package", "name:(\"vim\" nothingelse)", true));
    }

    @Test
    void keywordFieldsAreCaseSensitiveAndExact() throws SearchException {
        assertEquals(List.of("3"), ids("package", "version:9.0", true));
        assertTrue(ids("package", "arch:X86_64", true).isEmpty());
    }

    @Test
    void prefixQueriesWork() throws SearchException {
        assertEquals(List.of("1"), ids("package", "filename:(kernel-default*)", true));
    }

    @Test
    void errataAreFoundByAdvisory() throws SearchException {
        List<String> ids = ids("errata", "(name:(RHSA-2020\\:1234))", true);
        assertEquals("10", ids.get(0));
        assertFalse(ids.contains("11"));
    }

    @Test
    void errataAreFoundByNotesAndProduct() throws SearchException {
        // D1: the old server never indexed these fields
        assertEquals(List.of("10"), ids("errata", "(notes:(reboot))", true));
        assertEquals(2, ids("errata", "(product:(suse))", true).size());
    }

    @Test
    void errataTextIsTokenizedWithoutNgrams() throws SearchException {
        assertEquals(List.of("10"), ids("errata", "(description:(kernel))", true));
        assertTrue(ids("errata", "(description:(erne))", true).isEmpty());
        // notes and product are free text as well, a single letter must not match them
        assertTrue(ids("errata", "(notes:(kernel) product:(kernel))", false).isEmpty());
    }

    @Test
    void systemsAreFoundByHostnameFragmentsAndIpPrefix() throws SearchException {
        assertEquals(List.of("100"), ids("server", "hostname:(web*)", true));
        assertEquals(List.of("100"), ids("server", "ipaddr:(10.0.*)", true));
        assertEquals("100", fixture.service().search("server", "name:(web)", true).get(0).getId());
    }

    @Test
    void systemHitsCarryTheUuid() throws SearchException {
        assertEquals("uuid-db", fixture.service().search("server", "name:(db-server)", true).get(0).getUuid());
    }

    @Test
    void numberRanges() throws SearchException {
        assertEquals(List.of("100"), ids("server", "ram:{0 TO 4096}", true));
        assertEquals(List.of("101"), ids("server", "ram:{4096 TO 9223372036854775807}", true));
        assertEquals(2, ids("server", "cpuMHz:{2000 TO 9223372036854775807}", true).size());
        assertEquals(2, ids("server", "cpuNumberOfCpus:{0 TO 8}", true).size());
    }

    @Test
    void matchingFieldValueOfANumberIsDecoded() throws SearchException {
        Hit hit = fixture.service().search("server", "ram:{0 TO 4096}", true).get(0);
        assertEquals("ram", hit.getMatchingField());
        assertEquals("2048", hit.getMatchingFieldValue());
    }

    @Test
    void dateRanges() throws SearchException {
        assertEquals(List.of("101"), ids("server", "checkin:[\"197001010000\" TO \"202001010000\"]", true));
        assertEquals(List.of("100"), ids("server", "registered:{\"202101010000\" TO \"202201010000\"}", true));
    }

    @Test
    void anUnparsableQueryIsAQueryError() {
        SearchException e = assertThrows(SearchException.class, () -> fixture.service().search("package",
                "name:(unclosed", false));
        assertEquals(Kind.QUERY, e.getKind());
    }

    @Test
    void anUnknownIndexIsAnIndexError() {
        SearchException e = assertThrows(SearchException.class, () -> fixture.service().search("nope", "a", false));
        assertEquals(Kind.INDEX, e.getKind());
    }

    @Test
    void anEmptyIndexHasNoHits() throws SearchException {
        assertTrue(fixture.service().search("hwdevice", "description:(anything)", false).isEmpty());
        assertTrue(fixture.service().search("xccdfIdent", "identifier:(CVE-2020-1234)", false).isEmpty());
    }

    @Test
    void hardwareDevicesCarryTheServerId() throws IOException, SearchException {
        fixture.add("hwdevice", Row.of("id", 5, "serverId", 100, "classInfo", "NETWORK", "bus", "PCI",
                "detached", 0, "device", "eth0", "driver", "e1000", "description", "Intel Ethernet Controller",
                "vendorId", "8086", "pciType", 1));
        List<Hit> hits = fixture.service().search("hwdevice", "description:(ethernet)", false);
        assertEquals(1, hits.size());
        assertEquals("5", hits.get(0).getId());
        assertEquals("Intel Ethernet Controller", hits.get(0).getName());
        assertEquals("100", hits.get(0).getExtras().get("serverId"));
    }

    @Test
    void snapshotTagsAndCustomInfoAndIdentifiers() throws IOException, SearchException {
        fixture.add("snapshotTag", Row.of("id", 7, "snapshotId", 3, "tagNameId", 9, "serverId", 100, "orgId", 1,
                "name", "before-upgrade", "created", "2021-01-01 00-00-00", "modified", "2021-01-01 00-00-00"));
        Hit tag = fixture.service().search("snapshotTag", "name:(upgrade)", false).get(0);
        assertEquals("before-upgrade", tag.getName());
        assertEquals("100", tag.getExtras().get("serverId"));
        assertEquals("3", tag.getExtras().get("snapshotId"));

        fixture.add("serverCustomInfo", Row.of("keyId", 4, "serverId", 100, "value", "rack 12", "label", "location",
                "createdBy", 1, "created", "2021-01-01 00-00-00", "modified", "2021-01-01 00-00-00"));
        Hit info = fixture.service().search("serverCustomInfo", "value:(rack)", false).get(0);
        assertEquals("rack 12", info.getExtras().get("value"));
        assertEquals("100", info.getExtras().get("serverId"));

        fixture.add("xccdfIdent", Row.of("id", 1, "identifier", "CVE-2020-1234"));
        assertEquals("CVE-2020-1234",
                fixture.service().search("xccdfIdent", "identifier:(CVE-2020-1234 OR CVE-2021-4321)", false)
                        .get(0).getName());
    }

    @Test
    void anUpsertReplacesTheDocument() throws IOException, SearchException {
        fixture.addPackage(3, "emacs", "28", "1", "x86_64", "Editor");
        assertTrue(ids("package", "name:(vim)", true).isEmpty());
        assertEquals(List.of("3"), ids("package", "name:(emacs)", true));
    }

    @Test
    void theWeakTailOfALooseSearchIsCutButTheFirstTenAreKept() throws IOException, SearchException {
        for (int i = 0; i < 30; i++) {
            fixture.addPackage(100 + i, "kernel-extra" + i, "1", "1", "x86_64", "Extra kernel module");
            fixture.addPackage(200 + i, "lenox" + i, "1", "1", "x86_64", "Teaching tool");
        }
        List<Hit> hits = fixture.service().search("package", "name:(kernel)", false);
        assertEquals("kernel-extra", hits.get(0).getName().substring(0, 12));
        assertEquals(30, hits.stream().filter(h -> h.getName().startsWith("kernel")).count() - 2);
        assertTrue(hits.stream().noneMatch(h -> h.getName().startsWith("lenox")), "weak matches are cut");
        assertTrue(hits.size() >= 10);
    }

    @Test
    void completeMatchesAreKeptEvenIfTheyScoreLow() throws IOException, SearchException {
        for (int i = 0; i < 30; i++) {
            fixture.addPackage(100 + i, "kernel-extra" + i, "1", "1", "x86_64", "Extra module");
            fixture.addPackage(200 + i, "tool" + i, "1", "1", "x86_64", "Needs the kernel to run");
        }
        // the summary of tool<i> contains the word, but the name field is boosted, so these score lower
        List<Hit> hits = fixture.service().search("package", "(name:(kernel)^2 summary:(kernel))", false);
        assertEquals(30, hits.stream().filter(h -> h.getName().startsWith("tool")).count());
    }

    @Test
    void aFineGrainedSearchIsNeverCutBelowTheTopScore() throws IOException, SearchException {
        for (int i = 0; i < 30; i++) {
            fixture.addPackage(100 + i, "kernel-extra" + i, "1", "1", "x86_64", "Extra module");
            fixture.addPackage(200 + i, "tool" + i, "1", "1", "x86_64", "Needs the kernel to run");
        }
        // the name is boosted, so the summary-only matches score far below the top and are beyond the first ten
        List<Hit> hits = fixture.service().search("package", "(name:(kernel)^2 summary:(kernel))", true);
        assertEquals(30, hits.stream().filter(h -> h.getName().startsWith("tool")).count());
    }

    @Test
    void aLooseSearchShowsOnlyCompleteMatchesIfThereAreAny() throws IOException, SearchException {
        fixture.addPackage(100, "kernel-extra", "1", "1", "x86_64", "Extra module");
        fixture.addPackage(101, "lenox", "1", "1", "x86_64", "Shares only single letters with kernel");
        List<Hit> hits = fixture.service().search("package", "name:(kernel)", false);
        assertEquals(List.of("1", "100", "2"), hits.stream().map(Hit::getId).sorted().toList());
    }

    @Test
    void aLooseSearchWithoutCompleteMatchShowsNearMatches() throws IOException, SearchException {
        // a misspelled word
        List<Hit> hits = fixture.service().search("package", "name:(kernal)", false);
        assertTrue(hits.stream().anyMatch(h -> h.getName().equals("kernel-default")));
    }

    @Test
    void allWordsInAFieldMustMatchForACompleteMatch() throws IOException, SearchException {
        fixture.addPackage(100, "shared-library-extra", "1", "1", "x86_64", "x");
        fixture.addPackage(101, "shared-thing", "1", "1", "x86_64", "x");
        fixture.addPackage(102, "library-only", "1", "1", "x86_64", "x");
        List<Hit> hits = fixture.service().search("package", "(name:(shared library)^2 summary:(shared library))",
                false);
        assertEquals(List.of("100"), hits.stream().map(Hit::getId).toList());
        // with fine-grained search the words are alternatives, as before
        assertEquals(3, ids("package", "name:(shared library)", true).size());
    }

    @Test
    void aShortWordIsNoCompleteMatchAndDoesNotTurnTheRestOfTheQueryIntoOne() throws IOException,
            SearchException {
        fixture.addPackage(100, "vi", "1", "1", "x86_64", "The editor");
        // If the word vi were left out of the query of the complete matches, it would find all x86_64 packages
        // and show only those, kernel-default among them.
        List<Hit> hits = fixture.service().search("package", "(name:(vi)^2 summary:(vi)) AND (arch:x86_64)", false);
        assertTrue(hits.stream().anyMatch(h -> h.getId().equals("100")), "vi is found");
        assertTrue(hits.stream().noneMatch(h -> h.getId().equals("1")), "kernel-default has no vi");
    }

    private static List<Hit> hitsWithScores(float... scores) {
        List<Hit> hits = new java.util.ArrayList<>();
        for (int i = 0; i < scores.length; i++) {
            Hit hit = new Hit(String.valueOf(i), "hit" + i);
            hit.setScore(scores[i]);
            hits.add(hit);
        }
        return hits;
    }

    // ten hits at the best score, which are always kept, then four weaker ones
    private static final float[] SCORES = {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 0.8f, 0.4f, 0.2f, 0.1f};

    @Test
    void nearMatchesAreCutByTheirRatioToTheBestHit() throws IOException {
        SearchService defaults = fixture.service();
        assertEquals(11, defaults.cutNearMatches("package", "name", hitsWithScores(SCORES)).size());
        try (SearchFixture strict = new SearchFixture(Files.createTempDirectory(dir, "strict"),
                new Settings(Map.of()).set("search.near_match_ratio", "0.9"))) {
            assertEquals(10, strict.service().cutNearMatches("package", "name", hitsWithScores(SCORES)).size());
            // the other kinds of index have their own ratio
            assertEquals(11, strict.service().cutNearMatches("server", "name", hitsWithScores(SCORES)).size());
        }
        try (SearchFixture lenient = new SearchFixture(Files.createTempDirectory(dir, "lenient"),
                new Settings(Map.of()).set("search.near_match_ratio.errata_advisory", "0.05"))) {
            assertEquals(14, lenient.service().cutNearMatches("errata", "name", hitsWithScores(SCORES)).size());
            assertEquals(11, lenient.service().cutNearMatches("errata", "synopsis", hitsWithScores(SCORES)).size());
        }
    }

    @Test
    void theKeysOfTheOldServerAreIgnored() throws IOException {
        // absolute scores of Lucene 2, as in the defaults file of the old package, mean nothing here
        try (SearchFixture old = new SearchFixture(Files.createTempDirectory(dir, "old"),
                new Settings(Map.of()).set("search.score_threshold", "0.99")
                        .set("search.system_score_threshold", "0.99").set("search.errata_score_threshold", "0.99")
                        .set("search.errata.advisory_score_threshold", "0.99"))) {
            assertEquals(11, old.service().cutNearMatches("package", "name", hitsWithScores(SCORES)).size());
            assertEquals(11, old.service().cutNearMatches("server", "name", hitsWithScores(SCORES)).size());
            assertEquals(11, old.service().cutNearMatches("errata", "synopsis", hitsWithScores(SCORES)).size());
        }
    }

    @Test
    void aShortWordIsFoundAsAWordNotAsLettersInsideOtherWords() throws IOException, SearchException {
        fixture.addPackage(100, "vi", "1", "1", "x86_64", "The editor");
        for (int i = 0; i < 20; i++) {
            fixture.addPackage(200 + i, "device" + i, "1", "1", "x86_64", "A device");
        }
        // the package vi, and vim whose summary starts with the word Vi. The 20 devices only contain the letters.
        List<Hit> hits = fixture.service().search("package", "(name:(vi)^2 summary:(vi))", false);
        assertEquals(List.of("100", "3"), hits.stream().map(Hit::getId).sorted().toList());
    }

    @Test
    void theWholeWordOfAHostnameIsFoundNotItsFragment() throws IOException, SearchException {
        fixture.addServer(102, "web-010", "web-010.example.com", "10.0.9.9", 1024,
                Instant.parse("2021-06-01T10:15:30Z"), "uuid-010");
        // 01 is a word of the first system and a part of the word 010 of the new one
        assertEquals(List.of("100"), fixture.service().search("server", "hostname:(01)", false).stream()
                .map(Hit::getId).toList());
        // with three or more characters, fragments are still found
        assertTrue(ids("server", "hostname:(010)", true).contains("102"));
        assertTrue(ids("server", "hostname:(xamp)", true).contains("100"));
    }

    @Test
    void anExactWordRanksAboveWordsThatContainIt() throws IOException, SearchException {
        fixture.addPackage(100, "kernels-extra", "1", "1", "x86_64", "Many things");
        fixture.addPackage(101, "kernel", "1", "1", "x86_64", "Just that");
        List<Hit> hits = fixture.service().search("package", "name:(kernel)", false);
        assertEquals("kernel", hits.get(0).getName());
        assertTrue(hits.stream().anyMatch(h -> h.getName().equals("kernels-extra")), "the fragment is found too");
        assertEquals("name", hits.get(0).getMatchingField());
    }

    @Test
    void theWholeWordsOnlyAddScoreAndNeverMakeAHit() throws IOException, SearchException {
        fixture.add("xccdfIdent", Row.of("id", 1, "identifier", "CVE-2020-1234"));
        fixture.add("xccdfIdent", Row.of("id", 2, "identifier", "CVE-2021-9999"));
        // both contain the word cve, but a fine-grained search needs all words of the query
        assertEquals(List.of("1"), ids("xccdfIdent", "identifier:(CVE-2020-1234)", true));
        // a loose search finds the other identifier as a near match only if nothing matches completely
        assertEquals(List.of("1"), fixture.service().search("xccdfIdent", "identifier:(CVE-2020-1234)", false).stream()
                .map(Hit::getId).toList());
    }

    @Test
    void maxHitsLimitsTheList() throws Exception {
        fixture.close();
        Path other = Files.createTempDirectory(dir, "limited");
        try (SearchFixture limited = new SearchFixture(other,
                new Settings(Map.of()).set("search.max_hits_returned", "1"))) {
            limited.addPackage(1, "kernel-default", "5", "1", "x86_64", "kernel");
            limited.addPackage(2, "kernel-source", "5", "1", "noarch", "kernel");
            assertEquals(1, limited.service().search("package", "name:(kernel)", false).size());
        }
        fixture = new SearchFixture(Files.createTempDirectory(dir, "again"));
    }
}
