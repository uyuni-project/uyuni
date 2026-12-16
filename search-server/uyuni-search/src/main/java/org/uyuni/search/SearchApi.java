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

import java.util.List;

/**
 * The operations of the search server, in plain typed form. Transports (XML-RPC today, JSON over HTTP in
 * phase 2) only translate to and from this interface.
 */
public interface SearchApi {

    /**
     * Full-text search in one index.
     * @param sessionId id of the web session of the requesting user
     * @param indexName one of the index names
     * @param query query in Lucene syntax
     * @param fineGrained true to require all n-grams of a term
     * @return the hits, best first
     * @throws SearchException if the query is invalid or the search cannot run
     */
    List<Hit> search(long sessionId, String indexName, String query, boolean fineGrained) throws SearchException;

    /**
     * A predefined database query, {@code queryName:(param0, param1)}.
     * @param sessionId id of the web session of the requesting user
     * @param query the query
     * @return the matching objects, only with the id set
     * @throws SearchException if the query is invalid or the database fails
     */
    List<Hit> databaseSearch(long sessionId, String query) throws SearchException;

    /**
     * Triggers an indexing run at once and returns without waiting for it.
     * @param taskName the task name of the index
     * @return false if the name is unknown or scheduling failed
     */
    boolean updateIndex(String taskName);
}
