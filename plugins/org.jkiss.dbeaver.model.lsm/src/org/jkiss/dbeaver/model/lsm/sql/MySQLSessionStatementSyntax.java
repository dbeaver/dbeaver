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
package org.jkiss.dbeaver.model.lsm.sql;

import org.antlr.v4.runtime.CommonTokenStream;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardLexer;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.stm.STMSource;

import java.util.List;

/**
 * Extracts the parts of MySQL and MariaDB statements needed to track session tables.
 * Reads DDL headers even when the grammar does not recognize the rest of the statement.
 */
public final class MySQLSessionStatementSyntax {
    private MySQLSessionStatementSyntax() {
    }

    @Nullable
    public static Statement recognize(
        @NotNull String sql, boolean inspectExistingTables, boolean indexOperation
    ) {
        var tokens = new CommonTokenStream(new SQLStandardLexer(STMSource.fromString(sql).getStream()));
        while (tokens.LA(1) == SQLStandardLexer.Hashtag) {
            tokens.consume(); // An empty MySQL # line comment.
        }

        int first = tokens.LA(1);
        if (first == SQLStandardLexer.CREATE && (tokens.LA(2) == SQLStandardLexer.TEMPORARY ||
            tokens.LA(2) == SQLStandardLexer.OR && tokens.LA(4) == SQLStandardLexer.TEMPORARY)) {
            var parser = createParser(tokens);
            var head = parser.createTableHead();
            var name = nameParts(parser.tableName());
            return head.TEMPORARY() != null && parser.getNumberOfSyntaxErrors() == 0 && !name.isEmpty() ?
                new CreateTemporaryTable(name, head.IF() != null, head.REPLACE() != null) : null;
        }
        if (!inspectExistingTables) {
            return null;
        }
        if (indexOperation && (first == SQLStandardLexer.CREATE || first == SQLStandardLexer.DROP)) {
            var parser = createParser(tokens);
            var table = first == SQLStandardLexer.CREATE ?
                parser.createIndexStatement().tableName() : parser.dropIndexStatement().tableName();
            return new TableChange(nameParts(table), List.of());
        }
        if (first == SQLStandardLexer.ALTER && tokens.LA(2) == SQLStandardLexer.TABLE) {
            return alterTable(tokens);
        }
        return mayChangeTables(first, tokens) ? UnknownTableChanges.INSTANCE : null;
    }

    @Nullable
    private static TableChange alterTable(@NotNull CommonTokenStream tokens) {
        var parser = createParser(tokens);
        tokens.consume(); // ALTER
        tokens.consume(); // TABLE
        if (tokens.LA(1) == SQLStandardLexer.IF) {
            parser.ifExistsSpec();
        }
        var name = nameParts(parser.tableName());
        if (name.isEmpty() || parser.getNumberOfSyntaxErrors() > 0) {
            return null;
        }
        // JSqlParser cannot represent a qualified ALTER TABLE rename destination.
        return new TableChange(name, renamedTable(parser));
    }

    @NotNull
    private static List<String> renamedTable(@NotNull SQLStandardParser parser) {
        var tokens = parser.getInputStream();
        int depth = 0;
        boolean actionStart = true;
        for (int token = tokens.LA(1); token != SQLStandardLexer.EOF; token = tokens.LA(1)) {
            tokens.consume();
            if (actionStart && token == SQLStandardLexer.RENAME &&
                tokens.LA(1) != SQLStandardLexer.COLUMN && tokens.LA(1) != SQLStandardLexer.INDEX && tokens.LA(1) != SQLStandardLexer.KEY) {
                if (tokens.LA(1) == SQLStandardLexer.TO || tokens.LA(1) == SQLStandardLexer.AS) {
                    tokens.consume();
                }
                var destination = nameParts(parser.tableName());
                if (parser.getNumberOfSyntaxErrors() == 0 && tokens.LA(1) != SQLStandardLexer.TO) {
                    return destination;
                }
            }
            // Commas in column types and expressions do not start a new ALTER action.
            if (token == SQLStandardLexer.LeftParen) {
                depth++;
            } else if (token == SQLStandardLexer.RightParen) {
                depth--;
            }
            actionStart = depth == 0 && token == SQLStandardLexer.Comma;
        }
        return List.of();
    }

    private static boolean mayChangeTables(int first, @NotNull CommonTokenStream tokens) {
        return switch (first) {
            case SQLStandardLexer.CALL, SQLStandardLexer.EXECUTE, SQLStandardLexer.DROP -> true;
            case SQLStandardLexer.SET -> "STATEMENT".equalsIgnoreCase(tokens.LT(2).getText());
            case SQLStandardLexer.BEGIN -> tokens.LA(2) == SQLStandardLexer.NOT && tokens.LA(3) == SQLStandardLexer.ATOMIC;
            default -> SQLConstants.KEYWORD_EXEC.equalsIgnoreCase(tokens.LT(1).getText());
        };
    }

    @NotNull
    private static SQLStandardParser createParser(@NotNull CommonTokenStream tokens) {
        var parser = new SQLStandardParser(tokens);
        parser.removeErrorListeners();
        return parser;
    }

    @NotNull
    private static List<String> nameParts(@Nullable SQLStandardParser.TableNameContext table) {
        return table == null || table.qualifiedName() == null ? List.of() :
            table.qualifiedName().identifier().stream().map(id -> id.getText()).toList();
    }

    public sealed interface Statement permits CreateTemporaryTable, TableChange, UnknownTableChanges {
    }

    public record CreateTemporaryTable(@NotNull List<String> name, boolean ifNotExists, boolean replace) implements Statement {
    }

    public record TableChange(@NotNull List<String> name, @NotNull List<String> renameDestination) implements Statement {
    }

    public enum UnknownTableChanges implements Statement {
        INSTANCE
    }
}
