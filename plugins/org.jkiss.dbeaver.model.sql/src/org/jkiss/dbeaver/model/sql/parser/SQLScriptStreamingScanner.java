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
package org.jkiss.dbeaver.model.sql.parser;

import org.eclipse.core.runtime.Assert;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.IDocument;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.text.parser.TPRuleBasedScanner;

final class SQLScriptStreamingScanner extends TPRuleBasedScanner {
    static final int OPEN_END = Integer.MAX_VALUE;

    @Nullable
    private SQLScriptReaderDocument readerDocument;

    @Override
    public void setRange(@NotNull IDocument document, int offset, int length) {
        SQLScriptReaderDocument reader = document instanceof SQLScriptReaderDocument streaming ? streaming : null;
        if (reader != null && !reader.isEof()) {
            // The loaded prefix does not bound the scan until EOF is known.
            Assert.isLegal(offset >= 0 && length >= 0);
            this.setRangeWithEnd(document, offset, offset + Math.min(length, OPEN_END - offset));
        } else {
            super.setRange(document, offset, length);
        }
        this.readerDocument = reader;
    }

    @Override
    protected int getRangeEnd() {
        int end = super.getRangeEnd();
        return this.readerDocument != null && this.readerDocument.isEof()
            ? Math.min(end, this.readerDocument.getLength())
            : end;
    }

    @Override
    protected int getColumnAt(@NotNull IDocument document, int offset) throws BadLocationException {
        return this.readerDocument != null
            ? offset - this.readerDocument.getLineStart(offset)
            : super.getColumnAt(document, offset);
    }

    @Override
    public boolean hasOnlyWhitespaceBeforeOnLine() {
        if (this.readerDocument == null) {
            return super.hasOnlyWhitespaceBeforeOnLine();
        }
        try {
            return this.readerDocument.hasOnlyWhitespaceBeforeOnLine(this.getOffset());
        } catch (BadLocationException e) {
            throw new IllegalStateException("Invalid SQL script line prefix", e);
        }
    }

    @Override
    public boolean isRangeEndAtLineEnd() {
        if (this.readerDocument == null) {
            return super.isRangeEndAtLineEnd();
        }
        int end = this.getRangeEnd();
        if (end == OPEN_END) {
            return false;
        }
        try {
            char ch = this.readerDocument.getChar(end);
            return ch == '\r' || ch == '\n';
        } catch (BadLocationException e) {
            return this.readerDocument.isEof() && end >= this.readerDocument.getLength();
        }
    }
}
