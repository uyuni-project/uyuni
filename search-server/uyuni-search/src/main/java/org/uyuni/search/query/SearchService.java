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

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.LeafReaderContext;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.ScoreMode;
import org.apache.lucene.search.SimpleCollector;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.util.FixedBitSet;
import org.uyuni.search.Hit;
import org.uyuni.search.SearchException;
import org.uyuni.search.SearchException.Kind;
import org.uyuni.search.config.Settings;
import org.uyuni.search.index.IndexDefinition;
import org.uyuni.search.index.IndexDefinitions;
import org.uyuni.search.index.IndexStore;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * Parses and runs a query on one index, drops hits below the score thresholds and returns the hits ordered by
 * relevance. Visibility filtering is not done here, see {@code Visibility}.
 */
public class SearchService {

    private static final Logger LOG = LogManager.getLogger(SearchService.class);

    /** Upper bound of hits fetched from the engine per query. */
    private static final int MAX_FETCHED_HITS = 100_000;
    /** More boolean clauses than the Lucene default, a long text has up to 15 n-grams per character. */
    private static final int MAX_CLAUSES = 65_536;
    private static final int EXPLAINED_HITS = 10;
    private static final int FIRST_HITS_EXEMPT_FROM_THRESHOLD = 10;
    /** Near matches below this fraction of the top score are never returned, the user may not see the top. */
    private static final float PRE_CUT = 0.1f;

    private final Map<String, IndexStore> stores;
    private final List<IndexDefinition> definitions;
    private final int maxHits;
    private final double scoreThreshold;
    private final double systemScoreThreshold;
    private final double errataScoreThreshold;
    private final double errataAdvisoryScoreThreshold;
    private final boolean explainResults;
    private final int minQueryNgram;

    /**
     * @param storesIn the open indexes, by index name
     * @param definitionsIn the index definitions
     * @param settings the configuration
     */
    public SearchService(Map<String, IndexStore> storesIn, List<IndexDefinition> definitionsIn, Settings settings) {
        this.stores = storesIn;
        this.definitions = definitionsIn;
        this.maxHits = settings.getInt("search.max_hits_returned", 0);
        warnAboutRemovedKeys(settings);
        this.scoreThreshold = settings.getDouble("search.near_match_ratio", .5);
        this.systemScoreThreshold = settings.getDouble("search.near_match_ratio.system", .5);
        this.errataScoreThreshold = settings.getDouble("search.near_match_ratio.errata", .5);
        this.errataAdvisoryScoreThreshold = settings.getDouble("search.near_match_ratio.errata_advisory", .3);
        this.explainResults = settings.getBoolean("search.log.explain.results");
        this.minQueryNgram = settings.getInt("search.min_query_ngram", 3);
        IndexSearcher.setMaxClauseCount(MAX_CLAUSES);
    }

    /**
     * The old server had the keys {@code search.score_threshold} and three more, absolute scores of Lucene 2 that
     * are read from the defaults file of the old package. Their values mean nothing here, where a near match needs a
     * fraction of the best score. They have new names, and the old ones are ignored.
     */
    private static void warnAboutRemovedKeys(Settings settings) {
        for (String key : List.of("search.score_threshold", "search.system_score_threshold",
                "search.errata_score_threshold", "search.errata.advisory_score_threshold")) {
            if (settings.getString(key) != null) {
                LOG.warn("{} of the old search server is ignored. Near matches are cut by search.near_match_ratio " +
                        "(and .system, .errata, .errata_advisory), a fraction of the best score", key);
            }
        }
    }

    /**
     * @param indexName an index name
     * @param queryText the query in Lucene syntax
     * @param fineGrained true to require all n-grams of a term
     * @return the hits, best first, with rank, score and matching field set
     * @throws SearchException if the query is invalid or the index cannot be read
     */
    public List<Hit> search(String indexName, String queryText, boolean fineGrained) throws SearchException {
        return searchInTiers(indexName, queryText, fineGrained).stream()
                .map(tier -> tier.cut().apply(tier.hits())).filter(hits -> !hits.isEmpty()).findFirst()
                .orElse(List.of());
    }

    /**
     * A group of hits, in the order they are to be shown.
     * @param hits the hits, best first
     * @param cut drops the weak hits of the hits that remain after the visibility check. It has to run after it,
     * as the threshold is a fraction of the best hit that the user can see.
     */
    public record Tier(List<Hit> hits, UnaryOperator<List<Hit>> cut) { }

    /**
     * Like {@link #search}, but without the decision which hits to show. A loose search has two groups, the hits
     * that match completely and the near matches (what a misspelled word finds). The caller shows the first group
     * that still has a hit after the visibility check. Deciding before it would show nothing to a user who cannot
     * see the complete matches. A fine-grained search has one group.
     * @param indexName an index name
     * @param queryText the query in Lucene syntax
     * @param fineGrained true to require all n-grams of a term
     * @return the groups, in the order they are to be shown
     * @throws SearchException if the query is invalid or the index cannot be read
     */
    public List<Tier> searchInTiers(String indexName, String queryText, boolean fineGrained)
            throws SearchException {
        IndexDefinition definition = IndexDefinitions.byName(definitions, indexName)
                .orElseThrow(() -> new SearchException(Kind.INDEX, "Unknown index: " + indexName));
        IndexStore store = stores.get(indexName);
        Query query = parse(store, queryText, fineGrained);
        Query completeMatches = fineGrained ? null : parseCompleteMatches(store, queryText);
        try {
            return store.search(searcher -> run(searcher, definition, query, completeMatches, queryText));
        }
        catch (IndexSearcher.TooManyClauses e) {
            throw new SearchException(Kind.QUERY, "Query is too complex: " + queryText, e);
        }
        catch (IOException e) {
            throw new SearchException(Kind.INDEX, e.getMessage(), e);
        }
    }

    private Query parse(IndexStore store, String queryText, boolean fineGrained) throws SearchException {
        try {
            return new UyuniQueryParser("name", store.queryAnalyzer(), fineGrained).parse(queryText);
        }
        catch (ParseException | IndexSearcher.TooManyClauses e) {
            throw new SearchException(Kind.QUERY, "Could not parse query: '" + queryText + "'", e);
        }
    }

    /** @return the query for the hits that match completely, or null if a short word makes that impossible */
    private Query parseCompleteMatches(IndexStore store, String queryText) throws SearchException {
        try {
            UyuniQueryParser parser = UyuniQueryParser.forCompleteMatches("name", store.queryAnalyzer(),
                    minQueryNgram);
            Query query = parser.parse(queryText);
            return parser.hasDroppedShortWord() ? null : query;
        }
        catch (ParseException | IndexSearcher.TooManyClauses e) {
            throw new SearchException(Kind.QUERY, "Could not parse query: '" + queryText + "'", e);
        }
    }

    private List<Tier> run(IndexSearcher searcher, IndexDefinition definition, Query query,
            Query completeMatches, String queryText) throws IOException {
        int fetch = Math.max(1, Math.min(MAX_FETCHED_HITS, searcher.getIndexReader().maxDoc()));
        TopDocs top = searcher.search(query, fetch);
        String matchingField = MatchingField.fieldOf(query, queryText);
        String firstField = MatchingField.firstFieldName(queryText);

        // Lucene 2 normalized all scores to a top score of 1 if the best score was above 1, the returned scores
        // keep that. The thresholds are relative to the top score, see isScoreAcceptable.
        float topScore = top.scoreDocs.length > 0 ? top.scoreDocs[0].score : 1;
        float scale = topScore > 1.0f ? 1.0f / topScore : 1;

        FixedBitSet complete = completeMatches == null ? null : matchingDocuments(searcher, completeMatches);
        // Only a loose search has two groups and is cut (complete is null for a fine-grained one, its hits all
        // match completely)
        List<Hit> completeHits = new ArrayList<>();
        List<Hit> hits = new ArrayList<>();
        for (int rank = 0; rank < top.scoreDocs.length; rank++) {
            ScoreDoc scoreDoc = top.scoreDocs[rank];
            float score = scoreDoc.score * scale;
            boolean isComplete = complete != null && complete.get(scoreDoc.doc);
            List<Hit> group = isComplete ? completeHits : hits;
            if (maxHits > 0 && group.size() >= maxHits) {
                continue;
            }
            if (complete != null && !isComplete && scoreDoc.score / topScore < PRE_CUT) {
                continue;
            }
            Document doc = searcher.storedFields().document(scoreDoc.doc);
            Hit hit = definition.hit().apply(doc);
            hit.setRank(rank);
            hit.setScore(score);
            hit.setMatchingField(matchingField);
            hit.setMatchingFieldValue(MatchingField.valueOf(doc, matchingField));
            group.add(hit);
            if (explainResults && rank < EXPLAINED_HITS) {
                LOG.debug("Hit {}: {}", hit, searcher.explain(query, scoreDoc.doc));
            }
        }
        UnaryOperator<List<Hit>> keepAll = visible -> visible;
        if (complete == null) {
            return List.of(new Tier(hits, keepAll));
        }
        return List.of(new Tier(completeHits, keepAll),
                new Tier(hits, visible -> cutNearMatches(definition.name(), firstField, visible)));
    }

    private static FixedBitSet matchingDocuments(IndexSearcher searcher, Query query) throws IOException {
        FixedBitSet matches = new FixedBitSet(searcher.getIndexReader().maxDoc());
        searcher.search(query, new SimpleCollector() {
            private int docBase;

            @Override
            protected void doSetNextReader(LeafReaderContext context) {
                docBase = context.docBase;
            }

            @Override
            public void collect(int doc) {
                matches.set(docBase + doc);
            }

            @Override
            public ScoreMode scoreMode() {
                return ScoreMode.COMPLETE_NO_SCORES;
            }
        });
        return matches;
    }

    /**
     * The cut of the near matches of a loose search, the hits that do not match completely. A query that has
     * no complete match is usually misspelled, and shares n-grams with many documents, so most of the tail is
     * noise. A hit needs a fraction of the score of the best hit, the first hits are always kept. The old server
     * used absolute thresholds, which depended on how Lucene 2 normalized the score of a query and cut valid
     * hits of queries with many clauses.
     * @param indexName the index
     * @param firstField the first field of the query, the old server cut advisory names by another threshold
     * @param hits the near matches that the user may see, best first
     * @return the hits that remain
     */
    List<Hit> cutNearMatches(String indexName, String firstField, List<Hit> hits) {
        if (hits.isEmpty()) {
            return hits;
        }
        double threshold = thresholdOf(indexName, firstField);
        float top = hits.get(0).getScore();
        List<Hit> kept = new ArrayList<>();
        for (int position = 0; position < hits.size(); position++) {
            if (position < FIRST_HITS_EXEMPT_FROM_THRESHOLD || hits.get(position).getScore() >= threshold * top) {
                kept.add(hits.get(position));
            }
        }
        return kept;
    }

    private double thresholdOf(String indexName, String firstField) {
        switch (indexName) {
            case "server":
            case "hwdevice":
            case "snapshotTag":
            case "serverCustomInfo":
                return systemScoreThreshold;
            case "errata":
                return "name".equals(firstField) ? errataAdvisoryScoreThreshold : errataScoreThreshold;
            default:
                return scoreThreshold;
        }
    }
}
