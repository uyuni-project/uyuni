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

import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/** Access to the checkpoint table {@code rhnIndexerWork}. */
public class IndexerWork {

    /**
     * Position of the last completed indexing run.
     * @param lastId the highest object id handled so far
     * @param lastModified database time of the start of the last completed run
     */
    public record Checkpoint(long lastId, Instant lastModified) {
        /** Checkpoint of an index that was never built. */
        public static final Checkpoint INITIAL = new Checkpoint(0, Instant.EPOCH);
    }

    private final Database db;

    /**
     * @param dbIn the database
     */
    public IndexerWork(Database dbIn) {
        this.db = dbIn;
    }

    /**
     * @param objectType the {@code object_type} of the index
     * @return the checkpoint, {@link Checkpoint#INITIAL} if there is none
     * @throws SQLException on database errors
     */
    public Checkpoint load(String objectType) throws SQLException {
        List<Row> rows = db.query("SELECT last_id, last_modified FROM rhnIndexerWork WHERE object_type = ?",
                ps -> ps.setString(1, objectType));
        if (rows.isEmpty()) {
            return Checkpoint.INITIAL;
        }
        Row row = rows.get(0);
        Instant modified = row.instant("last_modified");
        return new Checkpoint(row.truncated("last_id"), modified == null ? Instant.EPOCH : modified);
    }

    /**
     * Writes the checkpoint, inserting the row if it does not exist.
     * @param objectType the {@code object_type} of the index
     * @param checkpoint the new position
     * @throws SQLException on database errors
     */
    public void save(String objectType, Checkpoint checkpoint) throws SQLException {
        Database.Binder update = ps -> {
            ps.setLong(1, checkpoint.lastId());
            ps.setTimestamp(2, Timestamp.from(checkpoint.lastModified()));
            ps.setString(3, objectType);
        };
        int updated = db.update(
                "UPDATE rhnIndexerWork SET last_id = ?, last_modified = ? WHERE object_type = ?", update);
        if (updated == 0) {
            db.update("INSERT INTO rhnIndexerWork (last_id, last_modified, object_type) VALUES (?, ?, ?)", update);
        }
    }

    /**
     * Forgets the checkpoint, so that the next run indexes everything.
     * @param objectType the {@code object_type} of the index
     * @throws SQLException on database errors
     */
    public void delete(String objectType) throws SQLException {
        db.update("DELETE FROM rhnIndexerWork WHERE object_type = ?", ps -> ps.setString(1, objectType));
    }
}
