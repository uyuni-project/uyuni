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
import org.uyuni.search.db.IndexerWork;
import org.uyuni.search.db.IndexerWork.Checkpoint;
import org.uyuni.search.index.IndexDefinition;
import org.uyuni.search.index.IndexStore;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

/**
 * One indexing run of one index (specification section 7.3, with the fixes D2 to D7):
 *
 * <ol>
 *   <li>Read the checkpoint and the database clock. The database clock, taken before any row is read, becomes
 *       the next checkpoint, so rows changed during the run are read again by the next one.</li>
 *   <li>Read new and changed rows and upsert their documents. Every {@value #BATCH_SIZE} rows the documents are
 *       committed first, then the highest id is checkpointed. The time of the checkpoint stays until the run is
 *       complete, so an interrupted run reads all its changed rows again.</li>
 *   <li>Delete the documents of rows that no longer exist. Skipped if the list of existing rows could not be
 *       read, never treated as an empty table.</li>
 *   <li>Commit and write the final checkpoint.</li>
 * </ol>
 */
public class IndexJob {

    /** Number of documents between two commits. */
    static final int BATCH_SIZE = 1000;

    private static final Logger LOG = LogManager.getLogger(IndexJob.class);

    private final IndexDefinition definition;
    private final IndexStore store;
    private final Database db;
    private final IndexerWork work;

    /**
     * @param definitionIn the index to build
     * @param storeIn the index
     * @param dbIn the database
     */
    public IndexJob(IndexDefinition definitionIn, IndexStore storeIn, Database dbIn) {
        this.definition = definitionIn;
        this.store = storeIn;
        this.db = dbIn;
        this.work = new IndexerWork(dbIn);
    }

    /**
     * Runs once.
     * @return the number of documents written
     * @throws Exception on database or index errors. The run can simply be repeated.
     */
    public int run() throws Exception {
        if (store.needsCheckpointReset()) {
            work.delete(definition.objectType());
            store.checkpointWasReset();
        }
        Checkpoint checkpoint = work.load(definition.objectType());
        Instant runStart = db.now();
        LOG.info("Index {}: last id {}, last run {}", definition.name(), checkpoint.lastId(),
                checkpoint.lastModified());

        long[] state = {checkpoint.lastId(), 0, 0}; // highest id, rows since commit, rows total
        db.stream(definition.sourceSql(), ps -> bind(ps, checkpoint), row -> {
            String key = definition.keyOf().apply(row);
            store.upsert(definition.uniqueField(), key, definition.document().apply(row));
            if (definition.checkpointsId()) {
                state[0] = Math.max(state[0], row.truncated("id"));
            }
            state[2]++;
            if (++state[1] == BATCH_SIZE) {
                state[1] = 0;
                commitAndCheckpoint(new Checkpoint(state[0], checkpoint.lastModified()));
            }
        });
        int deleted = deleteStale();
        commitAndCheckpoint(new Checkpoint(state[0], runStart));
        LOG.info("Index {}: {} documents written, {} removed", definition.name(), state[2], deleted);
        return (int) state[2];
    }

    private void bind(PreparedStatement ps, Checkpoint checkpoint) throws SQLException {
        int position = 1;
        for (IndexDefinition.Param param : definition.sourceParams()) {
            switch (param) {
                case LAST_ID -> ps.setLong(position++, checkpoint.lastId());
                case LAST_MODIFIED -> ps.setTimestamp(position++, Timestamp.from(checkpoint.lastModified()));
                default -> throw new IllegalStateException("Unknown parameter " + param);
            }
        }
    }

    private void commitAndCheckpoint(Checkpoint checkpoint) throws Exception {
        store.commit();
        work.save(definition.objectType(), checkpoint);
    }

    private int deleteStale() throws Exception {
        Set<String> existing = new HashSet<>();
        try {
            db.query(definition.allKeysSql()).forEach(row -> existing.add(definition.keyOf().apply(row)));
        }
        catch (SQLException e) {
            LOG.warn("Index {}: cannot list the existing rows, not removing deleted ones this time",
                    definition.name(), e);
            return 0;
        }
        store.commit();
        Set<String> stale = store.keys();
        stale.removeAll(existing);
        if (!stale.isEmpty()) {
            store.delete(definition.uniqueField(), stale);
        }
        return stale.size();
    }
}
