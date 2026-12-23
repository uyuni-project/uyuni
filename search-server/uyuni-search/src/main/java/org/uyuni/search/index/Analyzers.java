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
import org.apache.lucene.analysis.CharArraySet;
import org.apache.lucene.analysis.DelegatingAnalyzerWrapper;
import org.apache.lucene.analysis.LowerCaseFilter;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.Tokenizer;
import org.apache.lucene.analysis.core.KeywordAnalyzer;
import org.apache.lucene.analysis.miscellaneous.ConditionalTokenFilter;
import org.apache.lucene.analysis.ngram.NGramTokenFilter;
import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.analysis.standard.StandardTokenizer;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.analysis.util.CharTokenizer;

import java.util.Map;

/** The analyzers of the text analysis described in section 5.1 of the specification. */
public final class Analyzers {

    /**
     * Every field that is expanded into n-grams has a companion with this suffix that holds its whole words. The
     * n-grams cannot tell the word {@code vi} from the letters in {@code device}, the words can.
     */
    public static final String WORD_SUFFIX = "_word";

    private final int minNgram;
    private final int maxNgram;
    private final int minTokenLengthToExpand;

    /**
     * @param minNgramIn shortest n-gram ({@code search.min_ngram})
     * @param maxNgramIn longest n-gram ({@code search.max_ngram})
     */
    public Analyzers(int minNgramIn, int maxNgramIn) {
        this(minNgramIn, maxNgramIn, 0);
    }

    private Analyzers(int minNgramIn, int maxNgramIn, int minTokenLengthToExpandIn) {
        this.minNgram = minNgramIn;
        this.maxNgram = maxNgramIn;
        this.minTokenLengthToExpand = minTokenLengthToExpandIn;
    }

    /**
     * The analyzers to parse queries with. A word is only expanded into n-grams of at least
     * {@code minQueryNgram} characters, shorter n-grams of a long word match almost everything and only add
     * noise. A word shorter than that is searched as it is, it is also an n-gram of the index.
     * @param minQueryNgram shortest n-gram of a query ({@code search.min_query_ngram})
     * @return analyzers for queries, those for indexing are unchanged
     */
    public Analyzers forQueries(int minQueryNgram) {
        return new Analyzers(Math.max(minNgram, minQueryNgram), maxNgram, Math.max(minNgram, minQueryNgram));
    }

    /**
     * Standard tokenization, lower case, then every token expanded into all of its n-grams.
     * @return the default text analyzer
     */
    public Analyzer ngram() {
        return new Analyzer() {
            @Override
            protected TokenStreamComponents createComponents(String fieldName) {
                Tokenizer source = new StandardTokenizer();
                return new TokenStreamComponents(source, grams(source));
            }

            @Override
            protected TokenStream normalize(String fieldName, TokenStream in) {
                return new LowerCaseFilter(in);
            }
        };
    }

    /**
     * Like {@link #ngram()}, but splits on white space, '.' and '-' only. Used for system name and hostname.
     * @return the server name analyzer
     */
    public Analyzer serverName() {
        return new Analyzer() {
            @Override
            protected TokenStreamComponents createComponents(String fieldName) {
                Tokenizer source = CharTokenizer.fromSeparatorCharPredicate(
                        c -> Character.isWhitespace(c) || c == '.' || c == '-');
                return new TokenStreamComponents(source, grams(source));
            }

            @Override
            protected TokenStream normalize(String fieldName, TokenStream in) {
                return new LowerCaseFilter(in);
            }
        };
    }

    /** @return analyzer that keeps the whole value as one, case sensitive token */
    public Analyzer keyword() {
        return new KeywordAnalyzer();
    }

    /** @return standard tokenization and lower case, without n-grams and without stop words */
    public Analyzer standard() {
        return new StandardAnalyzer(CharArraySet.EMPTY_SET);
    }

    /**
     * Like {@link #standard()} for the words of a system name: split at white space, '.' and '-', lower case, without
     * n-grams. This is the analyzer of {@code name_word} and {@code hostname_word} of the systems.
     * @return the analyzer for whole system names
     */
    public Analyzer serverNameWords() {
        return new Analyzer() {
            @Override
            protected TokenStreamComponents createComponents(String fieldName) {
                Tokenizer source = CharTokenizer.fromSeparatorCharPredicate(
                        c -> Character.isWhitespace(c) || c == '.' || c == '-');
                return new TokenStreamComponents(source, new LowerCaseFilter(source));
            }

            @Override
            protected TokenStream normalize(String fieldName, TokenStream in) {
                return new LowerCaseFilter(in);
            }
        };
    }

    /**
     * @param fallback analyzer for fields that are not listed
     * @param perField analyzers by field name
     * @return the analyzer for a whole index. A field that is not listed and ends in {@link #WORD_SUFFIX} is
     * analyzed as whole words, see {@link #standard()}
     */
    public static Analyzer perField(Analyzer fallback, Map<String, Analyzer> perField) {
        Analyzer words = new StandardAnalyzer(CharArraySet.EMPTY_SET);
        return new DelegatingAnalyzerWrapper(Analyzer.PER_FIELD_REUSE_STRATEGY) {
            @Override
            protected Analyzer getWrappedAnalyzer(String fieldName) {
                Analyzer listed = perField.get(fieldName);
                if (listed != null) {
                    return listed;
                }
                return fieldName.endsWith(WORD_SUFFIX) ? words : fallback;
            }
        };
    }

    private TokenStream grams(Tokenizer source) {
        TokenStream lowerCase = new LowerCaseFilter(source);
        if (minTokenLengthToExpand == 0) {
            return new NGramTokenFilter(lowerCase, minNgram, maxNgram, false);
        }
        CharTermAttribute term = lowerCase.addAttribute(CharTermAttribute.class);
        return new ConditionalTokenFilter(lowerCase, input -> new NGramTokenFilter(input, minNgram, maxNgram, false)) {
            @Override
            protected boolean shouldFilter() {
                return term.length() >= minTokenLengthToExpand;
            }
        };
    }
}
