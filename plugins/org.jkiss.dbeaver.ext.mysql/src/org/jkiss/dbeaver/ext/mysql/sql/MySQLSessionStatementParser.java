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
package org.jkiss.dbeaver.ext.mysql.sql;

import net.sf.jsqlparser.statement.UseStatement;
import net.sf.jsqlparser.statement.alter.RenameTableStatement;
import net.sf.jsqlparser.statement.truncate.Truncate;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.lsm.sql.MySQLSessionStatementSyntax;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLObjectOperation;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.parser.SQLScriptParser;
import org.jkiss.utils.CommonUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Recognizes statements that change the current database or affect temporary-table metadata.
 */
public final class MySQLSessionStatementParser {
    private static final Set<String> SESSION_COMMANDS = Set.of(
        SQLConstants.KEYWORD_CALL, SQLConstants.KEYWORD_EXEC, SQLConstants.KEYWORD_EXECUTE, SQLConstants.KEYWORD_SET
    );

    private MySQLSessionStatementParser() {
    }

    @NotNull
    public static List<Command> parse(
        @NotNull DBPDataSource dataSource,
        @NotNull SQLQuery query,
        @NotNull List<SQLObjectOperation> operations,
        boolean hasTemporaryTables
    ) {
        if (query.representsOneStatement() || query.getText().indexOf(';') < 0) {
            return parseStatement(dataSource, query, operations, hasTemporaryTables);
        }

        var commands = new ArrayList<Command>();
        for (var element : SQLScriptParser.parseScript(dataSource, query.getText())) {
            if (element instanceof SQLQuery part) {
                var operation = part.getObjectOperation();
                // Earlier statements in the selection may create temporary tables.
                commands.addAll(parseStatement(dataSource, part, operation == null ? List.of() : List.of(operation), true));
            }
        }
        return commands;
    }

    @NotNull
    private static List<Command> parseStatement(
        @NotNull DBPDataSource dataSource,
        @NotNull SQLQuery query,
        @NotNull List<SQLObjectOperation> operations,
        boolean hasTemporaryTables
    ) {
        String keyword = query.getFirstKeyword();
        if ((keyword == null || SQLConstants.KEYWORD_USE.equals(keyword)) && query.getStatement() instanceof UseStatement use) {
            return List.of(new UseDatabase(use.getName()));
        }
        if (keyword != null &&
            (hasTemporaryTables ? !query.mayBeDDLStatement() && !SESSION_COMMANDS.contains(keyword) : !"CREATE".equals(keyword))) {
            return List.of();
        }

        if (hasTemporaryTables) {
            if ((keyword == null || "RENAME".equals(keyword)) &&
                query.getStatement() instanceof RenameTableStatement rename && isMariaDBServer(dataSource)) {
                return rename.getTableNames().stream().<Command>map(pair -> new RenameTable(
                    pair.getKey().getNameParts().reversed(), pair.getValue().getNameParts().reversed()
                )).toList();
            }
            if ((keyword == null || SQLConstants.KEYWORD_TRUNCATE.equals(keyword)) && query.getStatement() instanceof Truncate truncate) {
                return List.of(new RefreshTable(truncate.getTable().getNameParts().reversed()));
            }
        }

        boolean indexOperation = operations.stream().anyMatch(op -> op.objectKind() == SQLObjectOperation.ObjectKind.INDEX);
        var syntax = MySQLSessionStatementSyntax.recognize(query.getText(), hasTemporaryTables, indexOperation);
        return switch (syntax) {
            case MySQLSessionStatementSyntax.CreateTemporaryTable create ->
                List.of(new CreateTemporaryTable(create.name(), create.ifNotExists(), create.replace()));
            case MySQLSessionStatementSyntax.TableChange change -> List.of(change.renameDestination().isEmpty() ?
                new RefreshTable(change.name()) : new RenameTable(change.name(), change.renameDestination()));
            case MySQLSessionStatementSyntax.UnknownTableChanges ignored when operations.isEmpty() -> List.of(RefreshAllTables.INSTANCE);
            case null, default -> hasTemporaryTables ? tableOperations(operations) : List.of();
        };
    }

    @NotNull
    private static List<Command> tableOperations(@NotNull List<SQLObjectOperation> operations) {
        var commands = new ArrayList<Command>();
        for (var operation : operations) {
            if (operation.objectKind() == SQLObjectOperation.ObjectKind.TABLE) {
                switch (operation.operation()) {
                    case ALTER -> commands.add(new RefreshTable(operation.qualifiedNameParts()));
                    case DROP -> commands.add(new DropTable(operation.qualifiedNameParts()));
                    default -> {
                    }
                }
            }
        }
        return commands;
    }

    private static boolean isMariaDBServer(@NotNull DBPDataSource dataSource) {
        String version = dataSource.getInfo().getDatabaseProductVersion();
        return CommonUtils.notEmpty(version).toLowerCase(Locale.ROOT).contains("mariadb");
    }

    public sealed interface Command permits UseDatabase, CreateTemporaryTable, RefreshTable, RenameTable, DropTable, RefreshAllTables {
    }

    public record UseDatabase(@NotNull String name) implements Command {
    }

    public record CreateTemporaryTable(@NotNull List<String> name, boolean ifNotExists, boolean replace) implements Command {
    }

    public record RefreshTable(@NotNull List<String> name) implements Command {
    }

    public record RenameTable(@NotNull List<String> source, @NotNull List<String> destination) implements Command {
    }

    public record DropTable(@NotNull List<String> name) implements Command {
    }

    public enum RefreshAllTables implements Command {
        INSTANCE
    }
}
