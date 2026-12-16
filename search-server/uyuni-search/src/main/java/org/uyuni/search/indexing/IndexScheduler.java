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
package org.uyuni.search.indexing;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.uyuni.search.db.Database;
import org.uyuni.search.index.IndexDefinition;
import org.uyuni.search.index.IndexDefinitions;
import org.uyuni.search.index.IndexStore;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runs the indexing jobs: all at the start, then every {@code search.schedule.interval} milliseconds, and on
 * demand. Every index has its own thread, so runs of one index never overlap. A failed run (for example because
 * the database is down) is logged and retried at the next interval.
 */
public class IndexScheduler implements AutoCloseable {

    private static final Logger LOG = LogManager.getLogger(IndexScheduler.class);

    private final List<IndexDefinition> definitions;
    private final long intervalMillis;
    private final Map<String, IndexJob> jobs = new LinkedHashMap<>();
    private final Map<String, IndexStatus> status = new LinkedHashMap<>();
    private final Map<String, ScheduledExecutorService> executors = new LinkedHashMap<>();
    private final Map<String, AtomicBoolean> onDemandQueued = new LinkedHashMap<>();
    private volatile boolean closing;

    /**
     * @param definitionsIn the indexes
     * @param stores the open indexes by index name
     * @param db the database
     * @param intervalMillisIn time between the starts of two runs of an index
     */
    public IndexScheduler(List<IndexDefinition> definitionsIn, Map<String, IndexStore> stores, Database db,
            long intervalMillisIn) {
        this.definitions = definitionsIn;
        this.intervalMillis = intervalMillisIn;
        for (IndexDefinition definition : definitionsIn) {
            jobs.put(definition.name(), new IndexJob(definition, stores.get(definition.name()), db));
            status.put(definition.name(), new IndexStatus());
            onDemandQueued.put(definition.name(), new AtomicBoolean());
            executors.put(definition.name(), Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "index-" + definition.name());
                thread.setDaemon(true);
                return thread;
            }));
        }
    }

    /** Starts the periodic runs. The first one starts at once. */
    public void start() {
        LOG.info("Indexing every {} ms", intervalMillis);
        definitions.forEach(definition -> executors.get(definition.name()).execute(() -> periodic(definition)));
    }

    private void periodic(IndexDefinition definition) {
        long started = System.currentTimeMillis();
        runOnce(definition);
        long wait = Math.max(0, intervalMillis - (System.currentTimeMillis() - started));
        try {
            executors.get(definition.name()).schedule(() -> periodic(definition), wait, TimeUnit.MILLISECONDS);
        }
        catch (java.util.concurrent.RejectedExecutionException e) {
            LOG.debug("Scheduler for {} is shut down", definition.name());
        }
    }

    private void runOnce(IndexDefinition definition) {
        IndexStatus indexStatus = status.get(definition.name());
        indexStatus.started();
        try {
            jobs.get(definition.name()).run();
            indexStatus.succeeded();
        }
        catch (Exception e) {
            if (closing) {
                LOG.info("Indexing {} stopped by shutdown", definition.name());
            }
            else {
                LOG.error("Indexing {} failed, will retry", definition.name(), e);
            }
            indexStatus.failed(String.valueOf(e.getMessage()));
        }
    }

    /**
     * Schedules an immediate run, in addition to the periodic one. Returns at once.
     * @param taskName the task name of {@code admin.updateIndex}
     * @return false if the name is unknown or scheduling failed
     */
    public boolean updateNow(String taskName) {
        IndexDefinition definition = IndexDefinitions.byTaskName(definitions, taskName).orElse(null);
        if (definition == null) {
            LOG.info("Unknown index: {}", taskName);
            return false;
        }
        // One queued run is enough, it reads everything that changed before it starts.
        if (!onDemandQueued.get(definition.name()).compareAndSet(false, true)) {
            return true;
        }
        try {
            executors.get(definition.name()).execute(() -> {
                onDemandQueued.get(definition.name()).set(false);
                runOnce(definition);
            });
            return true;
        }
        catch (java.util.concurrent.RejectedExecutionException e) {
            LOG.warn("Cannot schedule {}", taskName, e);
            return false;
        }
    }

    /**
     * Runs every job once, in the calling thread. For operations and tests.
     * @throws Exception if a run fails
     */
    public void runAllNow() throws Exception {
        for (IndexJob job : jobs.values()) {
            job.run();
        }
    }

    /** @return the status of every index, by index name */
    public Map<String, IndexStatus> getStatus() {
        return status;
    }

    @Override
    public void close() {
        closing = true;
        executors.values().forEach(ScheduledExecutorService::shutdownNow);
        for (ScheduledExecutorService executor : executors.values()) {
            try {
                executor.awaitTermination(30, TimeUnit.SECONDS);
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
