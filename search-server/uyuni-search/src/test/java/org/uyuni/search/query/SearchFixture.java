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

import org.uyuni.search.config.Settings;
import org.uyuni.search.db.Row;
import org.uyuni.search.index.Analyzers;
import org.uyuni.search.index.IndexDefinition;
import org.uyuni.search.index.IndexDefinitions;
import org.uyuni.search.index.IndexStore;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** All indexes in a directory, filled with a few objects, and a search service on them. */
final class SearchFixture implements AutoCloseable {

    private final List<IndexDefinition> definitions = IndexDefinitions.all();
    private final Map<String, IndexStore> stores = new LinkedHashMap<>();
    private final SearchService service;

    SearchFixture(Path dir, Settings settings) throws IOException {
        Analyzers analyzers = new Analyzers(1, 5);
        Analyzers queryAnalyzers = analyzers.forQueries(settings.getInt("search.min_query_ngram", 3));
        for (IndexDefinition definition : definitions) {
            stores.put(definition.name(), new IndexStore(dir.resolve(definition.name()),
                    definition.analyzer().apply(analyzers), definition.analyzer().apply(queryAnalyzers)));
        }
        service = new SearchService(stores, definitions, settings);
    }

    SearchFixture(Path dir) throws IOException {
        this(dir, new Settings(Map.of()));
    }

    SearchService service() {
        return service;
    }

    void add(String index, Row row) throws IOException {
        IndexDefinition definition = definitions.stream().filter(d -> d.name().equals(index)).findFirst()
                .orElseThrow();
        stores.get(index).upsert(definition.uniqueField(), definition.keyOf().apply(row),
                definition.document().apply(row));
        stores.get(index).commit();
    }

    void addPackage(long id, String name, String version, String release, String arch, String summary)
            throws IOException {
        add("package", Row.of("id", id, "name", name, "epoch", null, "version", version, "release", release,
                "arch", arch, "description", summary + " description", "summary", summary));
    }

    void addErrata(long id, String advisory, String synopsis, String description, String notes) throws IOException {
        add("errata", Row.of("id", id, "advisory", advisory, "advisoryName", advisory, "product", "SUSE Linux",
                "description", description, "synopsis", synopsis, "topic", "topic of " + advisory,
                "solution", "update the package", "notes", notes));
    }

    void addServer(long id, String name, String hostname, String ip, long ram, Instant checkin, String uuid)
            throws IOException {
        add("server", Row.of("id", id, "name", name, "hostname", hostname, "ipaddr", ip, "ram", ram,
                "checkin", java.util.Date.from(checkin), "registered", java.util.Date.from(checkin),
                "uuid", uuid, "cpuMHz", "2400.4", "cpuNumberOfCpus", 4, "cpuModel", "Xeon"));
    }

    @Override
    public void close() throws IOException {
        for (IndexStore store : stores.values()) {
            store.close();
        }
    }
}
