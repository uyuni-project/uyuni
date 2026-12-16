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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StringField;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.store.FSDirectory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

class IndexStoreTest {

    @TempDir
    private Path dir;

    private static Document doc(String id) {
        Document doc = new Document();
        doc.add(new StringField("id", id, Field.Store.YES));
        return doc;
    }

    private IndexStore open() throws IOException {
        Analyzer keyword = new Analyzers(1, 5).keyword();
        return new IndexStore(dir.resolve("package"), keyword, keyword);
    }

    @Test
    void aNewIndexNeedsACheckpointReset() throws IOException {
        try (IndexStore store = open()) {
            assertTrue(store.needsCheckpointReset());
            store.checkpointWasReset();
            assertFalse(store.needsCheckpointReset());
        }
    }

    @Test
    void anIndexInTheCurrentFormatIsKept() throws IOException {
        try (IndexStore store = open()) {
            store.upsert("id", "1", doc("1"));
            store.commit();
        }
        try (IndexStore store = open()) {
            assertFalse(store.needsCheckpointReset());
            assertEquals(Set.of("1"), store.keys());
        }
    }

    @Test
    void anIndexWithoutTheFormatMarkerIsDeleted() throws IOException {
        try (FSDirectory other = FSDirectory.open(dir.resolve("package"));
             IndexWriter writer = new IndexWriter(other, new IndexWriterConfig())) {
            writer.addDocument(doc("old"));
            writer.commit();
        }
        try (IndexStore store = open()) {
            assertTrue(store.needsCheckpointReset());
            assertEquals(Set.of(), store.keys());
            assertEquals(0, store.documentCount());
        }
    }

    @Test
    void unknownFilesOfAnOldIndexAreDeleted() throws IOException {
        Files.createDirectories(dir.resolve("package"));
        Files.writeString(dir.resolve("package/segments_1"), "this is not a Lucene 9 index");
        try (IndexStore store = open()) {
            assertTrue(store.needsCheckpointReset());
            assertEquals(0, store.documentCount());
        }
    }

    @Test
    void upsertReplacesAndDeleteRemoves() throws IOException {
        try (IndexStore store = open()) {
            store.upsert("id", "1", doc("1"));
            store.upsert("id", "1", doc("1"));
            store.upsert("id", "2", doc("2"));
            store.commit();
            assertEquals(2, store.documentCount());
            assertEquals(Set.of("1", "2"), store.keys());

            store.delete("id", Set.of("1"));
            store.commit();
            assertEquals(Set.of("2"), store.keys());
        }
    }

    @Test
    void searchesOnlySeeCommittedDocuments() throws IOException {
        try (IndexStore store = open()) {
            store.upsert("id", "1", doc("1"));
            assertEquals(0, store.documentCount());
            store.commit();
            assertEquals(1, store.documentCount());
        }
    }
}
