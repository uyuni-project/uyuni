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
package org.uyuni.search.index;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.Document;
import org.uyuni.search.Hit;
import org.uyuni.search.db.Row;

import java.util.List;
import java.util.function.Function;

/**
 * Everything that is specific to one of the searchable object types: where the data comes from, how a row
 * becomes a document, how a document becomes a result.
 *
 * @param name index name, used in search requests and as directory name
 * @param taskName name accepted by {@code admin.updateIndex}, differs from the index name for packages
 * @param objectType value of {@code rhnIndexerWork.object_type}, not the one of the old server (see
 *        {@link IndexDefinitions#CHECKPOINT_PREFIX})
 * @param uniqueField name of the field holding the unique key of a document
 * @param analyzer creates the analyzer of the index
 * @param sourceSql selects the new and changed rows
 * @param sourceParams the parameters of {@code sourceSql}, in order
 * @param checkpointsId true if the highest id is part of the checkpoint, false for jobs driven by time only
 * @param allKeysSql selects the unique key columns of all rows, to find documents of deleted rows
 * @param keyOf the unique key of a row of {@code sourceSql} or {@code allKeysSql}
 * @param document builds the document of a row
 * @param hit builds the result for a stored document, without score, rank and matching field
 */
public record IndexDefinition(
        String name,
        String taskName,
        String objectType,
        String uniqueField,
        Function<Analyzers, Analyzer> analyzer,
        String sourceSql,
        List<Param> sourceParams,
        boolean checkpointsId,
        String allKeysSql,
        Function<Row, String> keyOf,
        Function<Row, Document> document,
        Function<Document, Hit> hit) {

    /** A parameter of the source query. */
    public enum Param {
        /** The highest object id of the last run. */
        LAST_ID,
        /** Database time of the start of the last run. */
        LAST_MODIFIED
    }
}
