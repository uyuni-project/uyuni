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

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.SortedDocValuesField;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.LeafReaderContext;
import org.apache.lucene.index.SegmentInfos;
import org.apache.lucene.index.SortedDocValues;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.DocIdSetIterator;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.SearcherFactory;
import org.apache.lucene.search.SearcherManager;
import org.apache.lucene.search.similarities.ClassicSimilarity;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.apache.lucene.util.Bits;
import org.apache.lucene.util.BytesRef;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * One Lucene index on disk, with its single writer. Searches see the state of the last {@link #commit()}.
 *
 * <p>The index carries a format marker in its commit data. An index without the marker (for example an
 * index of the old Lucene 2.x based search server) or with another one is deleted and starts empty. The
 * caller must then forget the database checkpoint, see {@link #needsCheckpointReset()}.
 */
public final class IndexStore implements Closeable {

    /** Increase when the analysis or the document layout changes, so that all indexes are rebuilt. */
    static final String FORMAT = "3";

    private static final Logger LOG = LogManager.getLogger(IndexStore.class);
    private static final String FORMAT_KEY = "uyuni-search.format";
    private static final String KEY_FIELD = "_key";

    /**
     * Reads from an index.
     * @param <T> the type of the result
     */
    @FunctionalInterface
    public interface SearcherFunction<T> {
        /**
         * @param searcher the searcher
         * @return the result
         * @throws IOException on index errors
         */
        T apply(IndexSearcher searcher) throws IOException;
    }

    private final Analyzer analyzer;
    private final Analyzer queryAnalyzer;
    private final Directory directory;
    private final IndexWriter writer;
    private final SearcherManager searchers;
    private volatile boolean checkpointReset;

    /**
     * Opens or creates the index.
     * @param path the directory of this index
     * @param analyzerIn the analyzer of the index, used for indexing
     * @param queryAnalyzerIn the analyzer for parsing queries, must produce terms that exist in the index
     * @throws IOException on index errors
     */
    public IndexStore(Path path, Analyzer analyzerIn, Analyzer queryAnalyzerIn) throws IOException {
        this.analyzer = analyzerIn;
        this.queryAnalyzer = queryAnalyzerIn;
        Files.createDirectories(path);
        Directory dir = FSDirectory.open(path);
        if (!isCurrentFormat(dir)) {
            if (DirectoryReader.indexExists(dir) || hasFiles(path)) {
                LOG.warn("Index {} has an incompatible or unknown format, rebuilding it", path);
            }
            dir.close();
            deleteContents(path);
            dir = FSDirectory.open(path);
            checkpointReset = true;
        }
        this.directory = dir;

        IndexWriterConfig config = new IndexWriterConfig(analyzer);
        config.setSimilarity(new ClassicSimilarity());
        config.setRAMBufferSizeMB(64);
        this.writer = new IndexWriter(directory, config);
        this.writer.setLiveCommitData(Map.of(FORMAT_KEY, FORMAT).entrySet());
        this.writer.commit();
        this.searchers = new SearcherManager(writer, new SearcherFactory() {
            @Override
            public IndexSearcher newSearcher(IndexReader reader, IndexReader previous) {
                IndexSearcher searcher = new IndexSearcher(reader);
                searcher.setSimilarity(new ClassicSimilarity());
                return searcher;
            }
        });
    }

    private static boolean isCurrentFormat(Directory dir) {
        try {
            if (!DirectoryReader.indexExists(dir)) {
                return false;
            }
            return FORMAT.equals(SegmentInfos.readLatestCommit(dir).getUserData().get(FORMAT_KEY));
        }
        catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static boolean hasFiles(Path path) throws IOException {
        try (Stream<Path> files = Files.list(path)) {
            return files.findAny().isPresent();
        }
    }

    private static void deleteContents(Path path) throws IOException {
        try (Stream<Path> files = Files.list(path)) {
            for (Path file : (Iterable<Path>) files::iterator) {
                if (Files.isRegularFile(file)) {
                    Files.delete(file);
                }
            }
        }
    }

    /** @return the analyzer for parsing queries on this index */
    public Analyzer queryAnalyzer() {
        return queryAnalyzer;
    }

    /**
     * @return true if the index was created empty (new, or an incompatible one was deleted) and the database
     * checkpoint of this index has not yet been reset
     */
    public boolean needsCheckpointReset() {
        return checkpointReset;
    }

    /** Call after the database checkpoint was reset. */
    public void checkpointWasReset() {
        checkpointReset = false;
    }

    /**
     * Adds a document, replacing an existing one with the same key.
     * @param uniqueField the name of the unique field of the document
     * @param key the value of the unique field
     * @param doc the document
     * @throws IOException on index errors
     */
    public void upsert(String uniqueField, String key, Document doc) throws IOException {
        doc.add(new SortedDocValuesField(KEY_FIELD, new BytesRef(key)));
        writer.updateDocument(new Term(uniqueField, key), doc);
    }

    /**
     * Removes documents.
     * @param uniqueField the name of the unique field
     * @param keys the values of the unique field
     * @throws IOException on index errors
     */
    public void delete(String uniqueField, Collection<String> keys) throws IOException {
        Term[] terms = keys.stream().map(key -> new Term(uniqueField, key)).toArray(Term[]::new);
        writer.deleteDocuments(terms);
    }

    /**
     * Makes everything written so far durable and visible to searches.
     * @throws IOException on index errors
     */
    public void commit() throws IOException {
        writer.commit();
        searchers.maybeRefreshBlocking();
    }

    /**
     * @return the unique keys of all documents of the last commit
     * @throws IOException on index errors
     */
    public Set<String> keys() throws IOException {
        return search(searcher -> {
            Set<String> keys = new HashSet<>();
            for (LeafReaderContext leaf : searcher.getIndexReader().leaves()) {
                SortedDocValues values = leaf.reader().getSortedDocValues(KEY_FIELD);
                if (values == null) {
                    continue;
                }
                Bits live = leaf.reader().getLiveDocs();
                for (int doc = values.nextDoc(); doc != DocIdSetIterator.NO_MORE_DOCS; doc = values.nextDoc()) {
                    if (live == null || live.get(doc)) {
                        keys.add(values.lookupOrd(values.ordValue()).utf8ToString());
                    }
                }
            }
            return keys;
        });
    }

    /**
     * @return number of documents in the last commit
     * @throws IOException on index errors
     */
    public int documentCount() throws IOException {
        return search(searcher -> searcher.getIndexReader().numDocs());
    }

    /**
     * Runs a read operation on a consistent view of the index.
     * @param function the operation
     * @param <T> the result type
     * @return the result of the function
     * @throws IOException on index errors
     */
    public <T> T search(SearcherFunction<T> function) throws IOException {
        IndexSearcher searcher = searchers.acquire();
        try {
            return function.apply(searcher);
        }
        finally {
            searchers.release(searcher);
        }
    }

    @Override
    public void close() throws IOException {
        searchers.close();
        writer.close();
        directory.close();
    }
}
