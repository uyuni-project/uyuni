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

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.uyuni.search.config.Settings;
import org.uyuni.search.db.Database;
import org.uyuni.search.db.ErrataQueries;
import org.uyuni.search.db.IndexerWork;
import org.uyuni.search.db.Visibility;
import org.uyuni.search.index.Analyzers;
import org.uyuni.search.index.IndexDefinition;
import org.uyuni.search.index.IndexDefinitions;
import org.uyuni.search.index.IndexStore;
import org.uyuni.search.indexing.IndexScheduler;
import org.uyuni.search.indexing.IndexStatus;
import org.uyuni.search.query.SearchService;
import org.uyuni.search.rpc.HttpTransport;
import org.uyuni.search.rpc.XmlRpcHandler;

import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Wires the parts together: indexes, indexing jobs, search, transport. The database does not have to be
 * available at start, indexing retries until it is.
 */
public class SearchServer implements AutoCloseable {

    private static final Logger LOG = LogManager.getLogger(SearchServer.class);

    private final Settings settings;
    private final List<IndexDefinition> definitions = IndexDefinitions.all();
    private final Map<String, IndexStore> stores = new LinkedHashMap<>();
    private final Database db;
    private final IndexScheduler scheduler;
    private final SearchApi api;
    private HttpTransport transport;

    /**
     * Opens the indexes. Does not start anything.
     * @param settingsIn the configuration
     * @throws IOException if an index cannot be opened
     */
    public SearchServer(Settings settingsIn) throws IOException {
        this.settings = settingsIn;
        this.db = new Database(settings.jdbcUrl(), settings.getString("db_user"), settings.getString("db_password"),
                settings.getInt("search.connection.maxPoolSize", 10));
        Analyzers analyzers = new Analyzers(settings.getInt("search.min_ngram", 1),
                settings.getInt("search.max_ngram", 5));
        Analyzers queryAnalyzers = analyzers.forQueries(settings.getInt("search.min_query_ngram", 3));
        Path indexDir = indexDirectory(settings);
        try {
            for (IndexDefinition definition : definitions) {
                stores.put(definition.name(), new IndexStore(indexDir.resolve(definition.name()),
                        definition.analyzer().apply(analyzers), definition.analyzer().apply(queryAnalyzers)));
            }
        }
        catch (IOException | RuntimeException e) {
            closeStores();
            throw e;
        }
        this.scheduler = new IndexScheduler(definitions, stores, db,
                settings.getLong("search.schedule.interval", 300_000));
        this.api = new DefaultSearchApi(new SearchService(stores, definitions, settings), new Visibility(db),
                new ErrataQueries(db), scheduler);
    }

    /**
     * @param settings the configuration
     * @return the directory holding one subdirectory per index
     */
    public static Path indexDirectory(Settings settings) {
        return Path.of(settings.getString("search.index_work_dir", "/var/lib/rhn/uyuni-search/indexes"));
    }

    /**
     * Starts the indexing jobs and the listener.
     * @throws IOException if the port cannot be bound
     */
    public void start() throws IOException {
        transport = new HttpTransport(InetAddress.getByName(settings.getString("search.rpc_address", "127.0.0.1")),
                settings.getInt("search.rpc_port", 2828), new XmlRpcHandler(api), this::health);
        transport.start();
        scheduler.start();
    }

    /** @return the API, for tests */
    public SearchApi getApi() {
        return api;
    }

    /** @return the port the listener is bound to */
    public int getPort() {
        return transport.getPort();
    }

    /** @return the indexing jobs, for tests and operations */
    public IndexScheduler getScheduler() {
        return scheduler;
    }

    /** @return the open indexes by index name, for tests */
    public Map<String, IndexStore> getStores() {
        return stores;
    }

    private String health() {
        StringBuilder json = new StringBuilder("{\"status\":\"ok\",\"indexes\":{");
        boolean first = true;
        for (Map.Entry<String, IndexStatus> entry : scheduler.getStatus().entrySet()) {
            IndexStatus status = entry.getValue();
            long documents = -1;
            try {
                documents = stores.get(entry.getKey()).documentCount();
            }
            catch (IOException e) {
                LOG.warn("Cannot count documents of {}", entry.getKey(), e);
            }
            json.append(first ? "" : ",").append('"').append(entry.getKey()).append("\":{")
                .append("\"documents\":").append(documents)
                .append(",\"running\":").append(status.isRunning())
                .append(",\"firstRunComplete\":").append(status.hasCompletedFirstRun())
                .append(",\"lastError\":").append(status.getLastError() == null ? "null" :
                        '"' + status.getLastError().replace("\\", "\\\\").replace("\"", "'")
                                .replaceAll("\\p{Cntrl}", " ") + '"')
                .append('}');
            first = false;
        }
        return json.append("}}\n").toString();
    }

    /**
     * Deletes all indexes and their checkpoints, so that the next start rebuilds everything. The service
     * must not run.
     * @param settings the configuration
     * @throws Exception on file errors. A database that cannot be reached is only logged, a fresh index resets
     * its checkpoint on its own.
     */
    public static void cleanIndexes(Settings settings) throws Exception {
        Path indexDir = indexDirectory(settings);
        for (IndexDefinition definition : IndexDefinitions.all()) {
            Path dir = indexDir.resolve(definition.name());
            if (java.nio.file.Files.isDirectory(dir)) {
                try (var files = java.nio.file.Files.list(dir)) {
                    for (Path file : (Iterable<Path>) files::iterator) {
                        java.nio.file.Files.delete(file);
                    }
                }
                java.nio.file.Files.delete(dir);
            }
        }
        try (Database db = new Database(settings.jdbcUrl(), settings.getString("db_user"),
                settings.getString("db_password"), 1)) {
            IndexerWork work = new IndexerWork(db);
            for (IndexDefinition definition : IndexDefinitions.all()) {
                work.delete(definition.objectType());
            }
        }
        catch (Exception e) {
            LOG.warn("Could not reset the checkpoints in the database, they are reset at the next start: {}",
                    e.getMessage());
        }
    }

    private void closeStores() {
        for (IndexStore store : stores.values()) {
            try {
                store.close();
            }
            catch (IOException e) {
                LOG.warn("Cannot close index", e);
            }
        }
    }

    @Override
    public void close() {
        if (transport != null) {
            transport.close();
        }
        scheduler.close();
        closeStores();
        db.close();
    }
}
