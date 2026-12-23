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

import org.uyuni.search.db.ErrataQueries;
import org.uyuni.search.db.Visibility;
import org.uyuni.search.indexing.IndexScheduler;
import org.uyuni.search.query.SearchService;

import java.util.List;

/** The search API on top of the Lucene indexes. */
public class DefaultSearchApi implements SearchApi {

    private final SearchService searchService;
    private final Visibility visibility;
    private final ErrataQueries errataQueries;
    private final IndexScheduler scheduler;

    /**
     * @param searchServiceIn runs queries
     * @param visibilityIn filters hits by what the user may see
     * @param errataQueriesIn the predefined database queries
     * @param schedulerIn the indexing jobs
     */
    public DefaultSearchApi(SearchService searchServiceIn, Visibility visibilityIn, ErrataQueries errataQueriesIn,
            IndexScheduler schedulerIn) {
        this.searchService = searchServiceIn;
        this.visibility = visibilityIn;
        this.errataQueries = errataQueriesIn;
        this.scheduler = schedulerIn;
    }

    @Override
    public List<Hit> search(long sessionId, String indexName, String query, boolean fineGrained)
            throws SearchException {
        // The first group with a visible hit is shown, see SearchService.searchInTiers
        for (SearchService.Tier tier : searchService.searchInTiers(indexName, query, fineGrained)) {
            List<Hit> visible = Visibility.isFiltered(indexName) ?
                    visibility.filter(sessionId, indexName, tier.hits()) : tier.hits();
            List<Hit> hits = tier.cut().apply(visible);
            if (!hits.isEmpty()) {
                return hits;
            }
        }
        return List.of();
    }

    @Override
    public List<Hit> databaseSearch(long sessionId, String query) throws SearchException {
        return errataQueries.run(sessionId, query);
    }

    @Override
    public boolean updateIndex(String taskName) {
        return scheduler.updateNow(taskName);
    }
}
