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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

class AnalyzersTest {

    private final Analyzers analyzers = new Analyzers(1, 5);

    static List<String> tokens(Analyzer analyzer, String text) throws IOException {
        return tokens(analyzer, "f", text);
    }

    static List<String> tokens(Analyzer analyzer, String field, String text) throws IOException {
        List<String> tokens = new ArrayList<>();
        try (TokenStream stream = analyzer.tokenStream(field, text)) {
            CharTermAttribute term = stream.addAttribute(CharTermAttribute.class);
            stream.reset();
            while (stream.incrementToken()) {
                tokens.add(term.toString());
            }
            stream.end();
        }
        return tokens;
    }

    @Test
    void textBecomesAllNgramsOfLengthOneToFive() throws IOException {
        List<String> tokens = tokens(analyzers.ngram(), "Abcdefg");
        assertEquals(List.of("a", "ab", "abc", "abcd", "abcde", "b", "bc", "bcd", "bcde", "bcdef", "c", "cd", "cde",
                "cdef", "cdefg", "d", "de", "def", "defg", "e", "ef", "efg", "f", "fg", "g"), tokens);
    }

    @Test
    void queriesDoNotUseShortNgramsOfLongWords() throws IOException {
        Analyzers forQueries = analyzers.forQueries(3);
        assertEquals(List.of("abc", "abcd", "abcde", "bcd", "bcde", "bcdef", "cde", "cdef", "cdefg", "def", "defg",
                "efg"), tokens(forQueries.ngram(), "Abcdefg"));
        // words shorter than the minimum stay as they are, they are n-grams of the index as well
        assertEquals(List.of("db", "7", "abc", "abcd", "bcd"), tokens(forQueries.ngram(), "db 7 abcd"));
        assertEquals(tokens(analyzers.ngram(), "abcdefg"), tokens(analyzers.forQueries(1).ngram(), "abcdefg"));
    }

    @Test
    void everyWordIsExpandedSeparately() throws IOException {
        List<String> tokens = tokens(analyzers.ngram(), "ab cd");
        assertEquals(List.of("a", "ab", "b", "c", "cd", "d"), tokens);
    }

    @Test
    void serverNamesAreSplitAtDotAndDash() throws IOException {
        List<String> tokens = tokens(analyzers.serverName(), "Web-01.example.com");
        assertTrue(tokens.containsAll(List.of("web", "01", "com", "examp", "ampl")));
        assertTrue(tokens.stream().noneMatch(t -> t.contains(".") || t.contains("-")));
    }

    @Test
    void theWordsOfASystemNameAreNotExpanded() throws IOException {
        assertEquals(List.of("web", "01", "example", "com"),
                tokens(analyzers.serverNameWords(), "Web-01.example.com"));
    }

    @Test
    void aCompanionFieldOfWholeWordsIsAnalyzedAsWordsWhateverTheIndexUses() throws IOException {
        Analyzer index = Analyzers.perField(analyzers.ngram(), java.util.Map.of("id", analyzers.keyword()));
        assertEquals(List.of("kernel", "default"), tokens(index, "name_word", "Kernel-Default"));
        assertEquals(tokens(analyzers.ngram(), "Kernel"), tokens(index, "name", "Kernel"));
        assertEquals(List.of("Kernel-Default"), tokens(index, "id", "Kernel-Default"));
    }

    @Test
    void keywordsStayWhole() throws IOException {
        assertEquals(List.of("x86_64"), tokens(analyzers.keyword(), "x86_64"));
        assertEquals(List.of("Kernel-Default"), tokens(analyzers.keyword(), "Kernel-Default"));
    }

    @Test
    void standardTextIsLowerCasedWithoutNgrams() throws IOException {
        assertEquals(List.of("the", "quick", "fox"), tokens(analyzers.standard(), "The quick FOX"));
    }
}
