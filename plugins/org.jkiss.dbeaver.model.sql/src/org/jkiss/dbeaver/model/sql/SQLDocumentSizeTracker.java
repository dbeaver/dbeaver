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
import org.eclipse.jface.text.DocumentEvent;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.IDocumentListener;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks the encoded byte length of an editor document and decides whether it exceeds a byte threshold.
 * <p>
 * The cache is synchronized and updated incrementally only for additive charsets. Stateful charsets
 * are recalculated from the document content on edits in the ambiguous threshold range to avoid drift
 * caused by per-fragment escape sequences. Callers must follow the thread-safety guarantees of the
 * underlying {@link IDocument}.
 */
public final class SQLDocumentSizeTracker implements IDocumentListener {
    private static final int MAX_INCREMENTAL_FRAGMENT_LENGTH = 64 * 1024;
    private static final int UTF_16_BOM_LENGTH = 2;
    private static final Map<Charset, Double> MAX_BYTES_PER_CHAR_CACHE = new ConcurrentHashMap<>();
    private static final Set<String> ADDITIVE_MULTIBYTE_CHARSETS = Set.of(
        "Shift_JIS",
        "EUC-JP",
        "EUC-KR",
        "GBK",
        "GB2312",
        "GB18030",
        "Big5",
        "Big5-HKSCS",
        "x-windows-949",
        "x-windows-950",
        "windows-31j",
        "x-Johab",
        "x-EUC-TW"
    );

    private final Object lock = new Object();
    @Nullable
    private final Runnable documentChangedCallback;

    @Nullable
    private IDocument document;
    @Nullable
    private Charset charset;
    private double maxBytesPerChar = -1;
    private boolean additiveCharset;
    private boolean cacheValid;
    private long byteLength = -1;
    private long revision;

    @Nullable
    private IDocument pendingDocument;
    @Nullable
    private Charset pendingCharset;
    private long pendingBaseByteLength = -1;
    private long pendingRemovedBytes = -1;

    public SQLDocumentSizeTracker() {
        this(null);
    }

    /**
     * Registers a callback invoked after a document change while the tracker lock is held.
     * The callback may re-enter tracker methods on the same thread but should stay short and
     * must not block on external locks.
     */
    public SQLDocumentSizeTracker(@Nullable Runnable documentChangedCallback) {
        this.documentChangedCallback = documentChangedCallback;
    }

    public void attach(@Nullable IDocument newDocument, @Nullable Charset newCharset) {
        IDocument oldDocument;
        synchronized (lock) {
            oldDocument = this.document;
            this.document = newDocument;
            this.charset = newCharset;
            this.maxBytesPerChar = newCharset != null ? getMaxBytesPerChar(newCharset) : -1;
            this.additiveCharset = newCharset != null && isAdditiveCharset(newCharset);
            this.cacheValid = false;
            this.byteLength = -1;
            clearPendingLocked();
            this.revision++;
        }
        if (oldDocument != null && oldDocument != newDocument) {
            oldDocument.removeDocumentListener(this);
        }
        if (newDocument != null && newDocument != oldDocument) {
            newDocument.addDocumentListener(this);
        }
    }

    public void detach() {
        IDocument oldDocument;
        synchronized (lock) {
            oldDocument = this.document;
            this.document = null;
            this.charset = null;
            this.maxBytesPerChar = -1;
            this.additiveCharset = false;
            this.cacheValid = false;
            this.byteLength = -1;
            clearPendingLocked();
            this.revision++;
        }
        if (oldDocument != null) {
            oldDocument.removeDocumentListener(this);
        }
    }

    @Nullable
    public Charset getAttachedCharset(@NotNull IDocument document) {
        synchronized (lock) {
            return this.document == document ? charset : null;
        }
    }

    public boolean isBigDocument(@NotNull IDocument document, @NotNull Charset charset, long boundary) {
        int documentLength = document.getLength();
        if (boundary < 0) {
            return true;
        }
        if (documentLength == 0) {
            return false;
        }
        // A surrogate pair is a single code point and can encode as one replacement byte, so the
        // minimum encoded size is half a byte per UTF-16 code unit. Use a conservative 2x bound.
        if (boundary <= Long.MAX_VALUE / 2 && documentLength > boundary * 2) {
            return true;
        }
        double maxBytes = getMaxBytesPerChar(document, charset);
        if (maxBytes > 0 && (double) documentLength * maxBytes <= boundary) {
            return false;
        }

        long currentRevision;
        synchronized (lock) {
            if (this.document == document && Objects.equals(this.charset, charset) && cacheValid) {
                return byteLength > boundary;
            }
            currentRevision = revision;
        }

        long computedLength = getEncodedLength(document.get(), charset);
        synchronized (lock) {
            if (this.document == document
                && Objects.equals(this.charset, charset)
                && !hasPendingLocked()
                && revision == currentRevision
                && !cacheValid) {
                byteLength = computedLength;
                cacheValid = true;
                revision++;
            }
        }
        return computedLength > boundary;
    }

    @Override
    public void documentAboutToBeChanged(DocumentEvent event) {
        IDocument eventDocument = event.getDocument();
        Charset currentCharset;
        long currentRevision;
        long removedBytes = -1;
        synchronized (lock) {
            clearPendingLocked();
            if (eventDocument != document || !cacheValid) {
                revision++;
                return;
            }
            if (charset == null || !additiveCharset) {
                cacheValid = false;
                byteLength = -1;
                revision++;
                return;
            }
            if (event.getLength() > MAX_INCREMENTAL_FRAGMENT_LENGTH) {
                cacheValid = false;
                byteLength = -1;
                revision++;
                return;
            }
            if (event.getLength() > 0 && event.getLength() == eventDocument.getLength() && isBomCharset(charset)) {
                // Removing all current content invalidates the cache: the document's single BOM may
                // appear or disappear with the replacement.
                cacheValid = false;
                byteLength = -1;
                revision++;
                return;
            }
            currentCharset = charset;
            currentRevision = revision;
        }

        CharSequence removedText = null;
        if (event.getLength() > 0) {
            try {
                removedText = eventDocument.get(event.getOffset(), event.getLength());
                removedBytes = getEncodedFragmentLength(removedText, currentCharset);
            } catch (BadLocationException e) {
                removedBytes = -1;
            }
        } else {
            removedBytes = 0;
        }
        if (isSurrogateSensitive(currentCharset) && (
            hasSurrogate(removedText)
                || hasSurrogateAround(eventDocument, event.getOffset(), event.getLength())
        )) {
            // Splitting or joining a surrogate pair can change the encoded byte length non-additively.
            removedBytes = -1;
        }

        synchronized (lock) {
            if (eventDocument != document
                || !cacheValid
                || !additiveCharset
                || !Objects.equals(charset, currentCharset)
                || revision != currentRevision) {
                cacheValid = false;
                byteLength = -1;
                clearPendingLocked();
                revision++;
                return;
            }
            if (removedBytes < 0) {
                cacheValid = false;
                byteLength = -1;
                clearPendingLocked();
                revision++;
                return;
            }
            pendingDocument = eventDocument;
            pendingCharset = currentCharset;
            pendingBaseByteLength = byteLength;
            pendingRemovedBytes = removedBytes;
            cacheValid = false;
            revision++;
        }
    }

    @Override
    public void documentChanged(DocumentEvent event) {
        IDocument eventDocument = event.getDocument();
        IDocument pendingDoc;
        Charset pendingCharsetValue;
        long pendingBase;
        long pendingRemoved;
        long operationRevision;
        synchronized (lock) {
            pendingDoc = pendingDocument;
            pendingCharsetValue = pendingCharset;
            pendingBase = pendingBaseByteLength;
            pendingRemoved = pendingRemovedBytes;
            clearPendingLocked();
            operationRevision = ++revision;
        }

        boolean canApply = pendingDoc == eventDocument && pendingCharsetValue != null && pendingRemoved >= 0;
        boolean invalidate = false;
        long insertedBytes = -1;
        if (canApply) {
            String insertedText = event.getText();
            int insertedLength = insertedText == null ? 0 : insertedText.length();
            int newLength = eventDocument.getLength();
            if (event.getLength() > MAX_INCREMENTAL_FRAGMENT_LENGTH
                || insertedLength > MAX_INCREMENTAL_FRAGMENT_LENGTH
                || isSurrogateSensitive(pendingCharsetValue) && hasSurrogate(insertedText)) {
                invalidate = true;
            } else if (isBomCharset(pendingCharsetValue) && (
                newLength == 0
                    || event.getLength() == 0 && insertedLength == newLength && newLength > 0
            )) {
                // Empty-to-non-empty and non-empty-to-empty transitions change the single document BOM.
                invalidate = true;
            } else {
                insertedBytes = getEncodedFragmentLength(insertedText, pendingCharsetValue);
            }
        }

        synchronized (lock) {
            if (eventDocument != document) {
                return;
            }
            if (canApply && revision == operationRevision) {
                if (!invalidate && insertedBytes >= 0 && additiveCharset && Objects.equals(charset, pendingCharsetValue)) {
                    byteLength = pendingBase - pendingRemoved + insertedBytes;
                    cacheValid = true;
                } else {
                    cacheValid = false;
                    byteLength = -1;
                }
                revision++;
            }
            if (documentChangedCallback != null) {
                documentChangedCallback.run();
            }
        }
    }

    private void clearPendingLocked() {
        pendingDocument = null;
        pendingCharset = null;
        pendingBaseByteLength = -1;
        pendingRemovedBytes = -1;
    }

    private boolean hasPendingLocked() {
        return pendingDocument != null;
    }

    private static long getEncodedLength(@Nullable CharSequence text, @Nullable Charset charset) {
        if (text == null || charset == null) {
            return 0;
        }
        return text.toString().getBytes(charset).length;
    }

    private static long getEncodedFragmentLength(@Nullable CharSequence text, @Nullable Charset charset) {
        long length = getEncodedLength(text, charset);
        if (length > 0 && isBomCharset(charset)) {
            // A standalone UTF-16 fragment carries its own BOM, while the cache already includes the
            // single BOM of the whole document.
            length -= UTF_16_BOM_LENGTH;
        }
        return length;
    }

    private static boolean isBomCharset(@Nullable Charset charset) {
        return charset != null && StandardCharsets.UTF_16.name().equals(charset.name());
    }

    private static boolean isSurrogateSensitive(@Nullable Charset charset) {
        if (charset == null) {
            return false;
        }
        String name = charset.name();
        return !StandardCharsets.UTF_16.name().equals(name)
            && !StandardCharsets.UTF_16LE.name().equals(name)
            && !StandardCharsets.UTF_16BE.name().equals(name);
    }

    private static boolean hasSurrogate(@Nullable CharSequence text) {
        if (text == null) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            if (Character.isSurrogate(text.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasSurrogateAround(@NotNull IDocument document, int offset, int length) {
        try {
            if (offset > 0 && Character.isSurrogate(document.getChar(offset - 1))) {
                return true;
            }
            int afterOffset = offset + length;
            return afterOffset >= 0 && afterOffset < document.getLength()
                && Character.isSurrogate(document.getChar(afterOffset));
        } catch (BadLocationException e) {
            return true;
        }
    }

    /**
     * Returns whether encoding concatenated fragments is additive for the given charset.
     * Stateful encodings (for example ISO-2022-JP) are intentionally excluded and recalculated fully.
     */
    private static boolean isAdditiveCharset(@NotNull Charset charset) {
        String name = charset.name();
        if (StandardCharsets.UTF_16.name().equals(name)
            || StandardCharsets.UTF_16LE.name().equals(name)
            || StandardCharsets.UTF_16BE.name().equals(name)
            || StandardCharsets.UTF_8.name().equals(name)
            || ADDITIVE_MULTIBYTE_CHARSETS.contains(name)) {
            return true;
        }
        try {
            return charset.newEncoder().maxBytesPerChar() <= 1.0f;
        } catch (Exception e) {
            return false;
        }
    }

    private double getMaxBytesPerChar(@NotNull IDocument document, @NotNull Charset charset) {
        synchronized (lock) {
            if (this.document == document && Objects.equals(this.charset, charset)) {
                return maxBytesPerChar;
            }
        }
        return getMaxBytesPerChar(charset);
    }

    private static double getMaxBytesPerChar(@NotNull Charset charset) {
        return MAX_BYTES_PER_CHAR_CACHE.computeIfAbsent(charset, SQLDocumentSizeTracker::computeMaxBytesPerChar);
    }

    private static double computeMaxBytesPerChar(@NotNull Charset charset) {
        try {
            return charset.newEncoder().maxBytesPerChar();
        } catch (Exception e) {
            return -1;
        }
    }
}
