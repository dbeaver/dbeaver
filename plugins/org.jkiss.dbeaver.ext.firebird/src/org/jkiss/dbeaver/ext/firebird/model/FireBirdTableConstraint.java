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
package org.jkiss.dbeaver.ext.firebird.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.generic.model.GenericTableBase;
import org.jkiss.dbeaver.ext.generic.model.GenericUniqueKey;
import org.jkiss.dbeaver.model.meta.IPropertyValueValidator;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.meta.PropertyLength;
import org.jkiss.dbeaver.model.struct.DBSEntityConstraintType;
import org.jkiss.dbeaver.model.struct.rdb.DBSTableCheckConstraint;

/**
 * Firebird table constraint: primary key, unique key or CHECK constraint.
 * All types share this class, because a constraint created in the UI starts as primary key
 * and only becomes a CHECK constraint when the user changes its type.
 */
public class FireBirdTableConstraint extends GenericUniqueKey implements DBSTableCheckConstraint {

    private static final String CHECK_KEYWORD = "CHECK";
    private static final String LINE_COMMENT = "--";
    private static final String BLOCK_COMMENT_START = "/*";
    private static final String BLOCK_COMMENT_END = "*/";
    private static final char ALTERNATIVE_QUOTE_PREFIX = 'q';
    private static final String ALTERNATIVE_QUOTE_OPEN = "([{<";
    private static final String ALTERNATIVE_QUOTE_CLOSE = ")]}>";

    @Nullable
    private String checkConstraintDefinition;

    public FireBirdTableConstraint(
        @NotNull GenericTableBase table,
        @NotNull String name,
        @NotNull DBSEntityConstraintType constraintType,
        @Nullable String checkConstraintDefinition,
        boolean persisted
    ) {
        super(table, name, null, constraintType, persisted);
        this.checkConstraintDefinition = checkConstraintDefinition;
    }

    /**
     * Condition of a CHECK constraint, without the CHECK keyword and the enclosing parentheses.
     */
    @Nullable
    @Override
    @Property(viewable = true, editable = true, length = PropertyLength.MULTILINE, order = 4,
        visibleIf = CheckConstraintValidator.class)
    public String getCheckConstraintDefinition() {
        return checkConstraintDefinition;
    }

    @Override
    public void setCheckConstraintDefinition(@Nullable String expression) {
        this.checkConstraintDefinition = expression;
    }

    /**
     * Extracts the condition from the source Firebird stores for a CHECK constraint, e.g. {@code CHECK (PRICE >= 0)}.
     * The source keeps the case of the CHECK keyword as written by the user.
     * If the condition ends with a line comment, the line break is kept: the condition is enclosed in parentheses
     * again when the DDL is generated, and the closing parenthesis must not become part of the comment.
     */
    @Nullable
    public static String extractCheckCondition(@Nullable String source) {
        if (source == null) {
            return null;
        }
        String condition = source.trim();
        if (condition.regionMatches(true, 0, CHECK_KEYWORD, 0, CHECK_KEYWORD.length())) {
            condition = condition.substring(CHECK_KEYWORD.length()).trim();
        }
        if (condition.startsWith("(") && findClosingParenthesis(condition) == condition.length() - 1) {
            condition = condition.substring(1, condition.length() - 1).trim();
        }
        if (endsInLineComment(condition)) {
            condition += "\n";
        }
        return condition;
    }

    /**
     * Returns the position of the parenthesis closing the one at position 0, skipping string literals, quoted names
     * and comments, or -1 if it is not closed.
     */
    private static int findClosingParenthesis(@NotNull String text) {
        int depth = 0;
        for (int i = 0; i < text.length(); ) {
            int next = skipLiteralOrComment(text, i);
            if (next != i) {
                i = next;
                continue;
            }
            char c = text.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
            i++;
        }
        return -1;
    }

    /**
     * True if the text ends inside a line comment ({@code -- ...} without a line break after it).
     */
    private static boolean endsInLineComment(@NotNull String text) {
        for (int i = 0; i < text.length(); ) {
            int next = skipLiteralOrComment(text, i);
            if (next == i) {
                i++;
            } else if (text.startsWith(LINE_COMMENT, i) && text.indexOf('\n', i) < 0) {
                return true;
            } else {
                i = next;
            }
        }
        return false;
    }

    /**
     * If a string literal, quoted name or comment starts at the given position, returns the position after its end
     * (the text length if it is not terminated). Otherwise returns the position itself.
     * A doubled quote inside a literal (escaped quote) is handled as the end of one literal and the start of the next.
     * Firebird 3+ alternative string literals ({@code q'{Bob's}'}) end only at their closing delimiter and a quote.
     */
    private static int skipLiteralOrComment(@NotNull String text, int pos) {
        if (text.startsWith(LINE_COMMENT, pos)) {
            int end = text.indexOf('\n', pos);
            return end < 0 ? text.length() : end + 1;
        }
        if (text.startsWith(BLOCK_COMMENT_START, pos)) {
            int end = text.indexOf(BLOCK_COMMENT_END, pos + BLOCK_COMMENT_START.length());
            return end < 0 ? text.length() : end + BLOCK_COMMENT_END.length();
        }
        int alternativeEnd = skipAlternativeQuotedLiteral(text, pos);
        if (alternativeEnd != pos) {
            return alternativeEnd;
        }
        char c = text.charAt(pos);
        if (c == '\'' || c == '"') {
            int end = text.indexOf(c, pos + 1);
            return end < 0 ? text.length() : end + 1;
        }
        return pos;
    }

    /**
     * If an alternative string literal {@code q'<delimiter>...<delimiter>'} starts at the given position, returns the
     * position after its end (the text length if it is not terminated). Otherwise returns the position itself.
     * The delimiters (), [], {} and <> are paired, any other character closes the literal itself.
     */
    private static int skipAlternativeQuotedLiteral(@NotNull String text, int pos) {
        if (Character.toLowerCase(text.charAt(pos)) != ALTERNATIVE_QUOTE_PREFIX
            || pos + 2 >= text.length()
            || text.charAt(pos + 1) != '\''
            || (pos > 0 && isIdentifierPart(text.charAt(pos - 1)))) {
            return pos;
        }
        char openDelimiter = text.charAt(pos + 2);
        int pairIndex = ALTERNATIVE_QUOTE_OPEN.indexOf(openDelimiter);
        char closeDelimiter = pairIndex < 0 ? openDelimiter : ALTERNATIVE_QUOTE_CLOSE.charAt(pairIndex);
        int end = text.indexOf(closeDelimiter + "'", pos + 3);
        return end < 0 ? text.length() : end + 2;
    }

    private static boolean isIdentifierPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }

    /**
     * Shows the CHECK condition for CHECK constraints only.
     */
    public static class CheckConstraintValidator implements IPropertyValueValidator<FireBirdTableConstraint, Object> {

        @Override
        public boolean isValidValue(@NotNull FireBirdTableConstraint constraint, @Nullable Object value) {
            return constraint.getConstraintType() == DBSEntityConstraintType.CHECK;
        }
    }
}
