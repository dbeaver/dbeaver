/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2026 DBeaver Corp and others
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jkiss.dbeaver.model.sql;

import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.IDocument;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class SQLDocumentSizeTrackerTest extends DBeaverUnitTest {

    @Test
    public void tracksIncrementalEditsForAdditiveCharset() throws Exception {
        Charset charset = StandardCharsets.UTF_8;
        SQLDocumentSizeTracker tracker = new SQLDocumentSizeTracker();
        Document document = new Document("a".repeat(100));
        int boundary = 100;
        tracker.attach(document, charset);

        Assertions.assertFalse(tracker.isBigDocument(document, charset, boundary));

        document.replace(0, 1, "é");
        Assertions.assertTrue(tracker.isBigDocument(document, charset, boundary));

        document.replace(0, 1, "a");
        Assertions.assertFalse(tracker.isBigDocument(document, charset, boundary));

        document.set("a".repeat(101));
        Assertions.assertTrue(tracker.isBigDocument(document, charset, boundary));

        document.set("");
        Assertions.assertFalse(tracker.isBigDocument(document, charset, boundary));
    }

    @Test
    public void handlesUtf16BomAcrossEmptyDocumentTransitions() throws Exception {
        Charset charset = StandardCharsets.UTF_16;
        SQLDocumentSizeTracker tracker = new SQLDocumentSizeTracker();
        Document document = new Document();
        int boundary = 100;
        tracker.attach(document, charset);

        Assertions.assertFalse(tracker.isBigDocument(document, charset, boundary));

        document.set("a".repeat(60));
        Assertions.assertTrue(tracker.isBigDocument(document, charset, boundary));

        document.set("");
        Assertions.assertFalse(tracker.isBigDocument(document, charset, boundary));

        document.set("a".repeat(49));
        Assertions.assertFalse(tracker.isBigDocument(document, charset, boundary));

        document.replace(49, 0, "a");
        Assertions.assertTrue(tracker.isBigDocument(document, charset, boundary));

        document.replace(0, document.getLength(), "");
        Assertions.assertFalse(tracker.isBigDocument(document, charset, boundary));
    }

    @Test
    public void recalculatesStatefulCharsetWithoutIncrementalDrift() throws Exception {
        Charset charset = Charset.forName("ISO-2022-JP");
        SQLDocumentSizeTracker tracker = new SQLDocumentSizeTracker();
        Document document = new Document("あいうえお");
        int boundary = (int) encodedLength(document, charset);
        tracker.attach(document, charset);

        assertMatchesFullEncoding(tracker, document, charset, boundary);
        Assertions.assertFalse(tracker.isBigDocument(document, charset, boundary));

        document.replace(0, 0, "あ");
        assertMatchesFullEncoding(tracker, document, charset, boundary);
        Assertions.assertTrue(tracker.isBigDocument(document, charset, boundary));

        document.replace(0, document.getLength(), "a");
        assertMatchesFullEncoding(tracker, document, charset, boundary);
        Assertions.assertFalse(tracker.isBigDocument(document, charset, boundary));

        document.replace(0, document.getLength(), "あいうえおかきくけこ");
        assertMatchesFullEncoding(tracker, document, charset, boundary);
        Assertions.assertTrue(tracker.isBigDocument(document, charset, boundary));

        document.replace(1, 2, "ア");
        assertMatchesFullEncoding(tracker, document, charset, boundary);
    }

    @Test
    public void usesEncoderMaxBytesPerCharForShortStatefulDocument() {
        Charset charset = Charset.forName("ISO-2022-JP");
        SQLDocumentSizeTracker tracker = new SQLDocumentSizeTracker();
        Document document = new Document("あ");
        int boundary = (int) encodedLength(document, charset) - 1;
        tracker.attach(document, charset);

        Assertions.assertTrue(tracker.isBigDocument(document, charset, boundary));
    }

    @Test
    public void handlesUtf8SurrogateBoundariesWithoutIncrementalDrift() throws Exception {
        Charset charset = StandardCharsets.UTF_8;
        SQLDocumentSizeTracker tracker = new SQLDocumentSizeTracker();
        Document document = new Document("a".repeat(90));
        int boundary = 92;
        tracker.attach(document, charset);

        assertMatchesFullEncoding(tracker, document, charset, boundary);
        Assertions.assertFalse(tracker.isBigDocument(document, charset, boundary));

        document.replace(90, 0, "\uD83D");
        assertMatchesFullEncoding(tracker, document, charset, boundary);
        Assertions.assertFalse(tracker.isBigDocument(document, charset, boundary));

        document.replace(91, 0, "\uDE00");
        assertMatchesFullEncoding(tracker, document, charset, boundary);
        Assertions.assertTrue(tracker.isBigDocument(document, charset, boundary));

        document.replace(91, 1, "");
        assertMatchesFullEncoding(tracker, document, charset, boundary);
        Assertions.assertFalse(tracker.isBigDocument(document, charset, boundary));
    }

    @Test
    public void handlesSurrogateBoundariesForNonUtf8AdditiveCharsets() throws Exception {
        assertSurrogateEditsTracked(Charset.forName("GB18030"), 92);
        assertSurrogateEditsTracked(Charset.forName("GBK"), 91);
        assertSurrogateEditsTracked(StandardCharsets.ISO_8859_1, 91);
    }

    @Test
    public void tracksCommonMultibyteCharsetNearThreshold() throws Exception {
        assertMultibyteCharsetNearThreshold(Charset.forName("GBK"), "中");
        assertMultibyteCharsetNearThreshold(Charset.forName("GB2312"), "中");
        assertMultibyteCharsetNearThreshold(Charset.forName("windows-31j"), "あ");
        assertMultibyteCharsetNearThreshold(Charset.forName("x-Johab"), "가");
        assertMultibyteCharsetNearThreshold(Charset.forName("x-EUC-TW"), "中");
    }

    @Test
    public void invalidatesCacheOnLargeFragments() throws Exception {
        Charset charset = StandardCharsets.UTF_8;
        SQLDocumentSizeTracker tracker = new SQLDocumentSizeTracker();
        Document document = new Document("a".repeat(90_000));
        int boundary = 100_000;
        tracker.attach(document, charset);

        assertMatchesFullEncoding(tracker, document, charset, boundary);
        document.replace(0, 70_000, "");
        assertMatchesFullEncoding(tracker, document, charset, boundary);
        document.replace(0, 20_000, "b".repeat(70_000));
        assertMatchesFullEncoding(tracker, document, charset, boundary);
        document.replace(0, document.getLength(), "c".repeat(120_000));
        assertMatchesFullEncoding(tracker, document, charset, boundary);
    }

    @Test
    public void usesNewCharsetAfterReattach() {
        SQLDocumentSizeTracker tracker = new SQLDocumentSizeTracker();
        Document document = new Document("a".repeat(60));
        tracker.attach(document, StandardCharsets.UTF_16);
        Assertions.assertTrue(tracker.isBigDocument(document, StandardCharsets.UTF_16, 100));
        Assertions.assertEquals(122L, encodedLength(document, StandardCharsets.UTF_16));

        tracker.attach(document, StandardCharsets.US_ASCII);
        Assertions.assertFalse(tracker.isBigDocument(document, StandardCharsets.US_ASCII, 100));
        Assertions.assertEquals(60L, encodedLength(document, StandardCharsets.US_ASCII));
    }

    @Test
    public void keepsUtf16SurrogateCodeUnitsAdditive() throws Exception {
        for (Charset charset : new Charset[] {StandardCharsets.UTF_16LE, StandardCharsets.UTF_16BE, StandardCharsets.UTF_16}) {
            SQLDocumentSizeTracker tracker = new SQLDocumentSizeTracker();
            Document document = new Document("a".repeat(45));
            int boundary = (int) encodedLength(document, charset) + 1;
            tracker.attach(document, charset);

            assertMatchesFullEncoding(tracker, document, charset, boundary);
            document.replace(45, 0, "\uD83D");
            assertMatchesFullEncoding(tracker, document, charset, boundary);
            document.replace(46, 0, "\uDE00");
            assertMatchesFullEncoding(tracker, document, charset, boundary);
            document.replace(46, 1, "");
            assertMatchesFullEncoding(tracker, document, charset, boundary);
        }
    }

    @Test
    public void handlesBoundaryShortcutEdgeCases() {
        Charset charset = StandardCharsets.UTF_8;
        SQLDocumentSizeTracker tracker = new SQLDocumentSizeTracker();
        Document document = new Document("a".repeat(10));
        tracker.attach(document, charset);

        Assertions.assertTrue(tracker.isBigDocument(document, charset, 5));
        Assertions.assertFalse(tracker.isBigDocument(document, charset, Long.MAX_VALUE));
        Assertions.assertFalse(tracker.isBigDocument(new Document(), charset, 0));
        Assertions.assertTrue(tracker.isBigDocument(new Document(), charset, -1));
    }

    @Test
    public void callsChangeCallbackOnlyForAttachedDocument() {
        AtomicInteger callbackCount = new AtomicInteger();
        SQLDocumentSizeTracker tracker = new SQLDocumentSizeTracker(callbackCount::incrementAndGet);
        Charset charset = StandardCharsets.UTF_8;
        Document first = new Document();
        Document second = new Document();
        tracker.attach(first, charset);

        first.set("a");
        Assertions.assertEquals(1, callbackCount.get());

        tracker.attach(second, charset);
        first.set("ab");
        Assertions.assertEquals(1, callbackCount.get());

        second.set("a");
        Assertions.assertEquals(2, callbackCount.get());

        tracker.detach();
        second.set("ab");
        Assertions.assertEquals(2, callbackCount.get());
    }

    @Test
    public void callbackCanReenterTrackerWithoutDeadlock() {
        AtomicReference<SQLDocumentSizeTracker> trackerReference = new AtomicReference<>();
        AtomicReference<Charset> observedCharset = new AtomicReference<>();
        Charset charset = StandardCharsets.UTF_8;
        Document document = new Document();
        SQLDocumentSizeTracker tracker = new SQLDocumentSizeTracker(() -> {
            SQLDocumentSizeTracker current = trackerReference.get();
            observedCharset.set(current.getAttachedCharset(document));
            Assertions.assertFalse(current.isBigDocument(document, charset, 10));
        });
        trackerReference.set(tracker);
        tracker.attach(document, charset);

        document.set("abc");
        Assertions.assertEquals(charset, observedCharset.get());
    }

    @Test
    public void concurrentReadsAndEditsDoNotLeaveStaleClassification() throws Exception {
        Charset charset = StandardCharsets.UTF_8;
        SQLDocumentSizeTracker tracker = new SQLDocumentSizeTracker();
        Document document = new SynchronizedDocument("a".repeat(101));
        int boundary = 100;
        tracker.attach(document, charset);
        Assertions.assertTrue(tracker.isBigDocument(document, charset, boundary));

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch firstSmallSet = new CountDownLatch(1);
        AtomicInteger readCount = new AtomicInteger();
        try {
            Future<?> writer = executor.submit(() -> {
                document.set("a".repeat(90));
                firstSmallSet.countDown();
                for (int i = 0; i < 200; i++) {
                    document.set(i % 2 == 0 ? "a".repeat(90) : "é".repeat(45));
                }
            });
            Future<?> reader = executor.submit(() -> {
                try {
                    Assertions.assertTrue(firstSmallSet.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
                for (int i = 0; i < 2_000; i++) {
                    Assertions.assertFalse(
                        tracker.isBigDocument(document, charset, boundary),
                        "Concurrent small document was classified as big"
                    );
                    readCount.incrementAndGet();
                }
            });
            writer.get(10, TimeUnit.SECONDS);
            reader.get(10, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
        Assertions.assertEquals(2_000, readCount.get());

        document.set("a".repeat(101));
        Assertions.assertTrue(tracker.isBigDocument(document, charset, boundary));
        Assertions.assertEquals(101L, encodedLength(document, charset));

        document.set("a".repeat(90));
        Assertions.assertFalse(tracker.isBigDocument(document, charset, boundary));
        Assertions.assertEquals(90L, encodedLength(document, charset));
    }

    private static void assertMultibyteCharsetNearThreshold(Charset charset, String multibyteChar) throws Exception {
        SQLDocumentSizeTracker tracker = new SQLDocumentSizeTracker();
        Document document = new Document("a".repeat(80));
        int boundary = 80;
        tracker.attach(document, charset);

        Assertions.assertFalse(tracker.isBigDocument(document, charset, boundary));
        document.replace(0, 1, multibyteChar);
        assertMatchesFullEncoding(tracker, document, charset, boundary);
        Assertions.assertTrue(tracker.isBigDocument(document, charset, boundary));
        document.replace(0, 1, "a");
        assertMatchesFullEncoding(tracker, document, charset, boundary);
        Assertions.assertFalse(tracker.isBigDocument(document, charset, boundary));
    }

    private static void assertSurrogateEditsTracked(Charset charset, int boundary) throws Exception {
        SQLDocumentSizeTracker tracker = new SQLDocumentSizeTracker();
        Document document = new Document("a".repeat(90));
        tracker.attach(document, charset);

        assertMatchesFullEncoding(tracker, document, charset, boundary);
        document.replace(90, 0, "\uD83D");
        assertMatchesFullEncoding(tracker, document, charset, boundary);
        document.replace(91, 0, "\uDE00");
        assertMatchesFullEncoding(tracker, document, charset, boundary);
        document.replace(91, 1, "");
        assertMatchesFullEncoding(tracker, document, charset, boundary);
        document.replace(91, 0, "x");
        assertMatchesFullEncoding(tracker, document, charset, boundary);
    }

    private static void assertMatchesFullEncoding(
        SQLDocumentSizeTracker tracker,
        IDocument document,
        Charset charset,
        int boundary
    ) {
        boolean expected = encodedLength(document, charset) > boundary;
        Assertions.assertEquals(expected, tracker.isBigDocument(document, charset, boundary));
    }

    private static long encodedLength(IDocument document, Charset charset) {
        return document.get().getBytes(charset).length;
    }

    private static final class SynchronizedDocument extends Document {
        SynchronizedDocument(String text) {
            super(text);
        }

        @Override
        public synchronized int getLength() {
            return super.getLength();
        }

        @Override
        public synchronized String get() {
            return super.get();
        }

        @Override
        public synchronized char getChar(int offset) throws BadLocationException {
            return super.getChar(offset);
        }

        @Override
        public synchronized void set(String text) {
            super.set(text);
        }

        @Override
        public synchronized void replace(int offset, int length, String text) throws BadLocationException {
            super.replace(offset, length, text);
        }

        @Override
        public synchronized void replace(int offset, int length, String text, long modificationStamp)
            throws BadLocationException {
            super.replace(offset, length, text, modificationStamp);
        }
    }
}
