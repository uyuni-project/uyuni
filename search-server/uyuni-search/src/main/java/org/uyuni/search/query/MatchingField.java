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

import org.apache.lucene.document.Document;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.QueryVisitor;
import org.uyuni.search.index.Analyzers;
import org.uyuni.search.index.NumberCodec;

import java.util.StringTokenizer;

/** Finds the field a query matched on, so the UI can show why a result was found. */
final class MatchingField {

    /** Number fields whose stored value is encoded with {@link NumberCodec}. */
    private static final java.util.Set<String> ENCODED_NUMBERS =
            java.util.Set.of("ram", "swap", "cpuMHz", "cpuNumberOfCpus");

    private MatchingField() {
    }

    /**
     * @param parsed the parsed query
     * @param queryText the query as sent by the client
     * @return the field of the first positive term of the query, or the first field named in the query text
     */
    static String fieldOf(Query parsed, String queryText) {
        FirstField visitor = new FirstField();
        parsed.visit(visitor);
        return visitor.field != null ? visitor.field : firstFieldName(queryText);
    }

    /**
     * @param doc the stored document
     * @param field the matching field
     * @return the stored value of the field, decoded for number fields, or an empty string
     */
    static String valueOf(Document doc, String field) {
        String value = doc.get(field);
        if (value == null) {
            return "";
        }
        if (ENCODED_NUMBERS.contains(field)) {
            try {
                return Long.toString(NumberCodec.decode(value));
            }
            catch (RuntimeException e) {
                return value;
            }
        }
        return value;
    }

    /**
     * @param queryText a query
     * @return the text before the first colon, without a leading bracket
     */
    static String firstFieldName(String queryText) {
        String text = queryText.startsWith("(") ? queryText.substring(1) : queryText;
        StringTokenizer tokens = new StringTokenizer(text, ":");
        return tokens.hasMoreTokens() ? tokens.nextToken() : "name";
    }

    private static final class FirstField extends QueryVisitor {
        private String field;

        @Override
        public boolean acceptField(String candidate) {
            if (field == null) {
                // a hit of the whole words of a field is a hit of the field
                field = candidate.endsWith(Analyzers.WORD_SUFFIX) ?
                        candidate.substring(0, candidate.length() - Analyzers.WORD_SUFFIX.length()) : candidate;
            }
            return true;
        }

        @Override
        public QueryVisitor getSubVisitor(BooleanClause.Occur occur, Query parent) {
            return occur == BooleanClause.Occur.MUST_NOT ? QueryVisitor.EMPTY_VISITOR : this;
        }
    }
}
