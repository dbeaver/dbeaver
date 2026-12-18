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
package org.jkiss.dbeaver.model.text.parser;


import org.eclipse.core.runtime.Assert;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.IDocument;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.sql.parser.rules.SQLDelimiterRule;
import org.jkiss.dbeaver.model.text.TextUtils;


/**
 * Rule based text scanner
 */
public class TPRuleBasedScanner implements TPCharacterScanner, TPTokenScanner, TPEvalScanner {

    private static final Log log = Log.getLog(TPRuleBasedScanner.class);

    /**
     * Internal setting for the un-initialized column cache.
     */
    private static final int UNDEFINED = -1;
    /**
     * The list of rules of this scanner
     */
    private TPRule[] fRules;
    /**
     * The token to be returned by default if no rule fires
     */
    private TPToken fDefaultReturnToken;
    /**
     * The document to be scanned
     */
    private IDocument fDocument;
    /**
     * The cached legal line delimiters of the document
     */
    private char[][] fDelimiters;
    /**
     * The offset of the next character to be read
     */
    private int fOffset;
    /**
     * The end offset of the range to be scanned
     */
    private int fRangeEnd;
    /**
     * The offset of the last read token
     */
    private int fTokenOffset;
    /**
     * The cached column of the current scanner position
     */
    private int fColumn;
    private boolean evalMode;

    /**
     * Creates a new rule based scanner which does not have any rule.
     */
    public TPRuleBasedScanner() {
    }

    /**
     * Configures the scanner with the given sequence of rules.
     *
     * @param rules the sequence of rules controlling this scanner
     */
    public void setRules(TPRule[] rules) {
        if (rules != null) {
            fRules = new TPRule[rules.length];
            System.arraycopy(rules, 0, fRules, 0, rules.length);
        } else
            fRules = null;
    }

    /**
     * Configures the scanner's default return token. This is the token
     * which is returned when none of the rules fired and EOF has not been
     * reached.
     *
     * @param defaultReturnToken the default return token
     * @since 2.0
     */
    public void setDefaultReturnToken(TPToken defaultReturnToken) {
        Assert.isNotNull(defaultReturnToken.getData());
        fDefaultReturnToken = defaultReturnToken;
    }

    @Override
    public void setRange(@NotNull final IDocument document, int offset, int length) {
        Assert.isLegal(document != null);
        int documentLength = document.getLength();
        int rangeLength = Math.min(length, documentLength - offset);
        this.checkRange(offset, rangeLength, documentLength);
        this.setRangeWithEnd(document, offset, offset + rangeLength);
    }

    protected final void setRangeWithEnd(@NotNull IDocument document, int offset, int end) {
        this.fRangeEnd = end;

        this.fDocument = document;
        this.fOffset = offset;
        this.fColumn = UNDEFINED;

        String[] delimiters = document.getLegalLineDelimiters();
        this.fDelimiters = new char[delimiters.length][];
        for (int i = 0; i < delimiters.length; i++)
            this.fDelimiters[i] = delimiters[i].toCharArray();

        if (this.fDefaultReturnToken == null)
            this.fDefaultReturnToken = TPTokenAbstract.UNDEFINED;
    }

    /**
     * Checks that the given range is valid.
     * See https://bugs.eclipse.org/bugs/show_bug.cgi?id=69292
     *
     * @param offset         the offset of the document range to scan
     * @param length         the length of the document range to scan
     * @param documentLength the document's length
     * @since 3.3
     */
    private void checkRange(int offset, int length, int documentLength) {
        Assert.isLegal(offset > -1);
        Assert.isLegal(length > -1);
        Assert.isLegal(offset + length <= documentLength);
    }

    protected int getRangeEnd() {
        return this.fRangeEnd;
    }

    @Override
    public int getTokenOffset() {
        return fTokenOffset;
    }

    @Override
    public int getTokenLength() {
        return this.getTokenEndOffset() - this.getTokenOffset();
    }

    /**
     * Returns offset of the next token or the end offset of the range to be scanned
     */
    public int getTokenEndOffset() {
        return Math.min(this.fOffset, this.getRangeEnd());
    }

    @Override
    public int getColumn() {
        if (fColumn == UNDEFINED) {
            try {
                this.fColumn = this.getColumnAt(this.fDocument, this.fOffset);
            } catch (BadLocationException ex) {
            }
        }
        return fColumn;
    }

    protected int getColumnAt(@NotNull IDocument document, int offset) throws BadLocationException {
        return offset - document.getLineOffset(document.getLineOfOffset(offset));
    }

    @Override
    public boolean hasOnlyWhitespaceBeforeOnLine() {
        return TextUtils.hasOnlyWhitespaceBeforeOnLine(this.fDocument, this.fOffset);
    }

    @Override
    public int getOffset() {
        return fOffset;
    }

    public boolean isRangeEndAtLineEnd() {
        if (fRangeEnd >= fDocument.getLength()) {
            return true;
        }
        try {
            char ch = fDocument.getChar(fRangeEnd);
            return ch == '\r' || ch == '\n';
        } catch (BadLocationException e) {
            return false;
        }
    }

    @Override
    public char[][] getLegalLineDelimiters() {
        return fDelimiters;
    }

    @Override
    public TPToken nextToken() {

        fTokenOffset = fOffset;
        fColumn = UNDEFINED;

        if (fRules != null) {
            for (TPRule fRule : fRules) {
                int offset = fOffset;
                TPToken token = (fRule.evaluate(this));
                if (!token.isUndefined()) {
                    return token;
                } else if (fOffset != offset) {
                    log.debug("Text parser rule inconsistency: "
                            + "rule failed and the scanned should have been fallbacked, "
                            + "but the current offset is different after attempt to evaluate " + fRule);
                    fOffset = offset;
                }
            }
        }

        if (read() == EOF)
            return TPTokenAbstract.EOF;
        return fDefaultReturnToken;
    }

    @Override
    public int read() {

        try {

            if (this.fOffset < this.getRangeEnd()) {
                try {
                    return fDocument.getChar(fOffset);
                } catch (BadLocationException e) {
                }
            }

            return EOF;

        } finally {
            ++fOffset;
            fColumn = UNDEFINED;
        }
    }

    @Override
    public void unread() {
        --fOffset;
        fColumn = UNDEFINED;
    }

    //////////////////////////////////////////////////////
    // Eval

    @Override
    public boolean isEvalMode() {
        return evalMode;
    }

    public void startEval() {
        this.evalMode = true;
    }

    public void endEval() {
        this.evalMode = false;
        if (fRules != null) {
            for (TPRule rule : fRules) {
                if (rule instanceof SQLDelimiterRule) {
                    ((SQLDelimiterRule) rule).changeDelimiter(null);
                }
            }
        }
    }

}


