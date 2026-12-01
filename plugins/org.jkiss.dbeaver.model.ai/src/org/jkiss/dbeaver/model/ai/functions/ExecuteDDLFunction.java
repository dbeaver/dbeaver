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
package org.jkiss.dbeaver.model.ai.functions;

import net.sf.jsqlparser.statement.CreateFunctionalStatement;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.alter.Alter;
import net.sf.jsqlparser.statement.alter.AlterOperation;
import net.sf.jsqlparser.statement.alter.AlterSession;
import net.sf.jsqlparser.statement.alter.AlterSystemStatement;
import net.sf.jsqlparser.statement.alter.RenameTableStatement;
import net.sf.jsqlparser.statement.comment.Comment;
import net.sf.jsqlparser.statement.create.index.CreateIndex;
import net.sf.jsqlparser.statement.create.synonym.CreateSynonym;
import net.sf.jsqlparser.statement.create.table.CreateTable;
import net.sf.jsqlparser.statement.create.table.ForeignKeyIndex;
import net.sf.jsqlparser.statement.create.view.AlterView;
import net.sf.jsqlparser.statement.create.view.CreateView;
import net.sf.jsqlparser.statement.drop.Drop;
import net.sf.jsqlparser.statement.refresh.RefreshMaterializedViewStatement;
import net.sf.jsqlparser.statement.truncate.Truncate;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPDataSourcePermission;
import org.jkiss.dbeaver.model.ai.AIFunctionContext;
import org.jkiss.dbeaver.model.ai.AIFunctionResult;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLObjectOperation;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.SQLQueryCategory;
import org.jkiss.utils.CommonUtils;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class ExecuteDDLFunction extends ExecuteSQLFunction {
    @NotNull
    @Override
    protected DBPDataSourcePermission getRequiredPermission() {
        return DBPDataSourcePermission.PERMISSION_EDIT_METADATA;
    }

    @Override
    protected void verifyPermissions(@NotNull DBCExecutionContext executionContext, @NotNull SQLQuery query) throws DBException {
        super.verifyPermissions(executionContext, query);
        DBPDataSourceContainer container = executionContext.getDataSource().getContainer();
        boolean dataAllowed = container.hasModifyPermission(DBPDataSourcePermission.PERMISSION_EDIT_DATA);
        boolean importAllowed = container.hasModifyPermission(DBPDataSourcePermission.PERMISSION_IMPORT_DATA);
        if (dataAllowed && importAllowed) {
            return;
        }
        List<String> tokens = tokenize(executionContext.getDataSource().getSQLDialect(), query.getText());
        String command = firstKeyword(tokens);
        boolean alteringTable = command.equals("ALTER") && tokens.size() > 1 && tokens.get(1).equalsIgnoreCase("TABLE");
        if (copiesSubscriptionData(tokens)
            || !dataAllowed && (command.equals("TRUNCATE") || command.equals("REFRESH") || createsData(query, tokens)
                || alteringTable && modifiesTableData(tokens, false))
            || !importAllowed && alteringTable && modifiesTableData(tokens, true)) {
            throw new DBException(CONNECTION_RESTRICTED_ERROR);
        }
    }

    private boolean copiesSubscriptionData(@NotNull List<String> tokens) {
        if (tokens.size() < 4 || !tokens.get(1).equalsIgnoreCase("SUBSCRIPTION")) {
            return false;
        }
        String command = firstKeyword(tokens);
        if (command.equals("CREATE")) {
            return !hasDisabledOption(tokens, "connect") && !hasDisabledOption(tokens, "enabled");
        }
        Identifier subscription = readIdentifier(tokens, 2);
        if (!command.equals("ALTER") || subscription == null || subscription.end() >= tokens.size()) {
            return false;
        }
        int action = subscription.end();
        if (tokens.get(action).equalsIgnoreCase("ENABLE")) {
            return true;
        }
        if (action + 1 < tokens.size() && tokens.get(action + 1).equalsIgnoreCase("PUBLICATION")) {
            if (tokens.get(action).equalsIgnoreCase("REFRESH")) {
                return !hasDisabledOption(tokens, "copy_data");
            }
            if (Set.of("SET", "ADD", "DROP").contains(tokens.get(action).toUpperCase(Locale.ROOT))) {
                return !hasDisabledOption(tokens, "refresh") && !hasDisabledOption(tokens, "copy_data");
            }
        }
        return false;
    }

    private boolean hasDisabledOption(@NotNull List<String> tokens, @NotNull String name) {
        boolean disabled = false;
        for (int i = 0; i + 2 < tokens.size(); i++) {
            if ((tokens.get(i).equalsIgnoreCase(name) || tokens.get(i).equalsIgnoreCase('"' + name + '"'))
                && tokens.get(i + 1).equals("=")) {
                String value = tokens.get(i + 2);
                if (value.length() >= 2 && (value.startsWith("'") && value.endsWith("'")
                    || value.charAt(0) == '"' && value.charAt(value.length() - 1) == '"')) {
                    value = value.substring(1, value.length() - 1);
                }
                disabled = Set.of("FALSE", "OFF", "NO", "0", "F", "FA", "FAL", "FALS", "N", "OF")
                    .contains(value.toUpperCase(Locale.ROOT));
            }
        }
        return disabled;
    }

    private boolean createsData(@NotNull SQLQuery query, @NotNull List<String> tokens) {
        if (!firstKeyword(tokens).equals("CREATE")) {
            return false;
        }
        int type = 1;
        boolean materialized = false;
        while (type < tokens.size() && Set.of("OR", "REPLACE", "ALTER", "GLOBAL", "LOCAL", "TEMP", "TEMPORARY", "UNLOGGED", "MATERIALIZED",
            "TRANSIENT", "DYNAMIC", "ICEBERG", "SNAPSHOT", "VOLATILE", "SET", "MULTISET")
            .contains(tokens.get(type).toUpperCase(Locale.ROOT))) {
            materialized |= tokens.get(type).equalsIgnoreCase("MATERIALIZED");
            type++;
        }
        boolean storage = type < tokens.size() && (Set.of("TABLE", "SCHEMA", "DATABASE", "CATALOG")
            .contains(tokens.get(type).toUpperCase(Locale.ROOT)) || materialized && tokens.get(type).equalsIgnoreCase("VIEW"));
        int start = type + 1;
        if (start + 2 < tokens.size() && tokens.get(start).equalsIgnoreCase("IF")
            && tokens.get(start + 1).equalsIgnoreCase("NOT") && tokens.get(start + 2).equalsIgnoreCase("EXISTS")) {
            start += 3;
        }
        Identifier target = readIdentifier(tokens, start);
        if (storage && target != null) {
            if (tokens.get(type).equalsIgnoreCase("DATABASE")) {
                for (int i = target.end(); i < tokens.size(); i++) {
                    String option = tokens.get(i);
                    if (option.equalsIgnoreCase("WITH")) {
                        continue;
                    }
                    if (option.equalsIgnoreCase("TEMPLATE")) {
                        return true;
                    }
                    if (option.equalsIgnoreCase("CONNECTION") && i + 1 < tokens.size()
                        && tokens.get(i + 1).equalsIgnoreCase("LIMIT")) {
                        i++;
                    }
                    if (i + 1 < tokens.size() && tokens.get(i + 1).equals("=")) {
                        i++;
                    }
                    i++;
                }
            }
            int option = target.end();
            if (option < tokens.size() && tokens.get(option).equals("(")) {
                option = skipParentheses(tokens, option);
            }
            if (option < tokens.size() && Set.of("SHALLOW", "DEEP").contains(tokens.get(option).toUpperCase(Locale.ROOT))) {
                option++;
            }
            if (option < tokens.size() && Set.of("CLONE", "COPY").contains(tokens.get(option).toUpperCase(Locale.ROOT))) {
                return true;
            }
            for (int i = option; materialized && i + 1 < tokens.size(); i++) {
                if (tokens.get(i).equalsIgnoreCase("AS") || tokens.get(i).equalsIgnoreCase("SELECT")) {
                    break;
                }
                if (tokens.get(i).equalsIgnoreCase("BUILD") && tokens.get(i + 1).equalsIgnoreCase("DEFERRED")) {
                    return false;
                }
                if (i + 2 < tokens.size() && tokens.get(i).equalsIgnoreCase("ON")
                    && tokens.get(i + 1).equalsIgnoreCase("PREBUILT") && tokens.get(i + 2).equalsIgnoreCase("TABLE")) {
                    return false;
                }
            }
        }
        if (storage && target != null) {
            // Check the final data clause first; a query CTE can also be named DATA.
            int depth = 0;
            for (int i = tokens.size() - 1; i >= target.end(); i--) {
                String token = tokens.get(i);
                if (token.equals(")")) {
                    depth++;
                } else if (token.equals("(")) {
                    depth--;
                } else if (depth == 0 && i + 1 < tokens.size() && token.equalsIgnoreCase("AS")
                    && Set.of("SELECT", "TABLE", "VALUES", "EXECUTE").contains(tokens.get(i + 1).toUpperCase(Locale.ROOT))) {
                    return true;
                } else if (depth == 0 && i + 1 < tokens.size() && token.equalsIgnoreCase("WITH")) {
                    if (tokens.get(i + 1).equalsIgnoreCase("DATA")) {
                        return true;
                    }
                    if (i + 2 < tokens.size() && tokens.get(i + 1).equalsIgnoreCase("NO")
                        && tokens.get(i + 2).equalsIgnoreCase("DATA")) {
                        return false;
                    }
                }
            }
        }
        Statement statement = query.getStatement();
        if (statement instanceof CreateTable table) {
            return table.getSelect() != null;
        }
        if (statement instanceof CreateView view) {
            return view.isMaterialized();
        }
        return storage && containsKeyword(tokens.subList(type + 1, tokens.size()), Set.of("SELECT", "VALUES"));
    }

    private boolean modifiesTableData(@NotNull List<String> tokens, boolean onlyImports) {
        int start = 2;
        while (start < tokens.size()) {
            if (tokens.get(start).equalsIgnoreCase("ONLY")) {
                start++;
            } else if (start + 1 < tokens.size() && tokens.get(start).equalsIgnoreCase("IF")
                && tokens.get(start + 1).equalsIgnoreCase("EXISTS")) {
                start += 2;
            } else {
                break;
            }
        }
        Identifier table = readIdentifier(tokens, start);
        if (table == null) {
            return false;
        }
        int operationStart = table.end();
        if (operationStart + 2 < tokens.size() && tokens.get(operationStart).equalsIgnoreCase("ON")
            && tokens.get(operationStart + 1).equalsIgnoreCase("CLUSTER")) {
            operationStart += 3;
        }
        int depth = 0;
        for (int i = operationStart; i + 1 < tokens.size(); i++) {
            String token = tokens.get(i);
            if (token.equals("(")) {
                depth++;
            } else if (token.equals(")")) {
                depth--;
            } else if (depth == 0 && (i == operationStart || tokens.get(i - 1).equals(","))) {
                String next = tokens.get(i + 1).toUpperCase(Locale.ROOT);
                boolean partition = Set.of("PARTITION", "SUBPARTITION", "PART").contains(next);
                if (token.equalsIgnoreCase("IMPORT") && (partition || next.equals("TABLESPACE"))) {
                    return true;
                }
                if (!onlyImports && (Set.of("UPDATE", "DELETE", "SWITCH").contains(token.toUpperCase(Locale.ROOT))
                    || Set.of("TRUNCATE", "DROP", "REPLACE", "ATTACH", "DETACH", "EXCHANGE", "MOVE")
                        .contains(token.toUpperCase(Locale.ROOT)) && partition
                    || token.equalsIgnoreCase("DISCARD") && (partition || next.equals("TABLESPACE"))
                    || Set.of("CLEAR", "MATERIALIZE").contains(token.toUpperCase(Locale.ROOT))
                        && Set.of("COLUMN", "TTL").contains(next))) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    protected boolean requiresModificationPermission(
        @NotNull DBCExecutionContext executionContext,
        @NotNull SQLQuery query
    ) throws DBException {
        List<String> tokens = tokenize(executionContext.getDataSource().getSQLDialect(), query.getText());
        return !(tokens.size() > 1 && tokens.get(0).equalsIgnoreCase("ALTER") && tokens.get(1).equalsIgnoreCase("SESSION")
            && !tokens.subList(0, tokens.size() - 1).contains(SQLConstants.DEFAULT_STATEMENT_DELIMITER));
    }

    @NotNull
    @Override
    public AIFunctionResult callFunction(@NotNull AIFunctionContext context, @NotNull Map<String, Object> parameters) throws DBException {
        return completionResult(executeQueries(context, parameters, null, 0));
    }

    @Override
    protected void verifyStatement(
        @NotNull AIFunctionContext context, @NotNull DBCExecutionContext executionContext, @NotNull SQLQuery query
    ) throws DBException {
        Statement statement = query.getStatement();
        SQLObjectOperation operation = query.getObjectOperation();
        requireStatement(operation != null || statement instanceof CreateFunctionalStatement
            || statement instanceof Truncate || statement instanceof RenameTableStatement
            || statement instanceof Comment || statement instanceof RefreshMaterializedViewStatement
            || statement instanceof AlterSystemStatement || statement instanceof AlterSession, SQLQueryCategory.DDL);
        if (statement instanceof CreateSynonym synonym && synonym.isPublicSynonym()) {
            verifyDatasourceScope(context);
        }
        if (statement instanceof CreateFunctionalStatement) {
            // Procedural-language bodies are opaque to JSQLParser and cannot be verified within a narrowed scope.
            verifyDatasourceScope(context);
        }
        // Cascades can affect dependencies that are not explicitly named in the statement.
        if (statement instanceof Truncate truncate && truncate.getCascade()
            || statement instanceof Drop drop && CommonUtils.safeCollection(drop.getParameters()).stream()
                .anyMatch(parameter -> parameter.equalsIgnoreCase("CASCADE"))) {
            verifyDatasourceScope(context);
        }
        if (statement instanceof Alter alter && CommonUtils.safeCollection(alter.getAlterExpressions()).stream()
            .anyMatch(expression -> CommonUtils.safeCollection(expression.getParameters()).stream()
                .anyMatch(parameter -> parameter.equalsIgnoreCase("CASCADE")))) {
            verifyDatasourceScope(context);
        }
        if (operation != null) {
            String type = operation.objectKind() == SQLObjectOperation.ObjectKind.OTHER && statement instanceof Drop drop
                ? drop.getType().toUpperCase(Locale.ROOT) : operation.objectKind().name();
            verifyDefinitionObject(context, executionContext, String.join(".", operation.qualifiedNameParts()),
                type, operation.operation() == SQLObjectOperation.Operation.CREATE);
        }
        if (statement instanceof CreateTable create) {
            // TODO: Verify partition parents for CREATE TABLE ... PARTITION OF.
            if (create.getSelect() != null) {
                verifyStatementObjects(context, executionContext, create.getSelect());
            }
            if (create.getLikeTable() != null) {
                verifyObject(context, executionContext, create.getLikeTable().getFullyQualifiedName());
            }
            for (var index : CommonUtils.safeCollection(create.getIndexes())) {
                Set<String> ignored = new HashSet<>();
                if (index instanceof ForeignKeyIndex foreignKey) {
                    verifyObject(context, executionContext, foreignKey.getTable().getFullyQualifiedName());
                    ignored.add(foreignKey.getTable().getFullyQualifiedName());
                }
                verifyDefinitionExpressions(context, executionContext, index.toString(), ignored);
            }
            for (var column : CommonUtils.safeCollection(create.getColumnDefinitions())) {
                List<String> specs = CommonUtils.safeList(column.getColumnSpecs());
                Set<String> references = new HashSet<>();
                for (int i = 0; i < specs.size(); i++) {
                    if (specs.get(i).equalsIgnoreCase("REFERENCES")) {
                        Identifier reference = readIdentifier(specs, i + 1);
                        if (reference == null) {
                            throw new DBException("Cannot determine referenced table");
                        }
                        verifyObject(context, executionContext, reference.name());
                        references.add(reference.name());
                    }
                }
                verifyDefinitionExpressions(context, executionContext, String.join(" ", specs), references);
            }
        } else if (statement instanceof CreateIndex create) {
            verifyObject(context, executionContext, create.getTable().getFullyQualifiedName());
            verifyDefinitionExpressions(context, executionContext, String.join(",", create.getIndex().getColumnsNames()), Set.of());
        } else if (statement instanceof CreateSynonym create) {
            verifyObject(context, executionContext, create.getFor());
        } else if (statement instanceof CreateView create) {
            verifyStatementObjects(context, executionContext, create.getSelect());
        } else if (statement instanceof AlterView alter) {
            verifyStatementObjects(context, executionContext, alter.getSelect());
        } else if (statement instanceof Alter alter) {
            for (var expression : CommonUtils.safeCollection(alter.getAlterExpressions())) {
                Set<String> references = new HashSet<>();
                if (expression.getFkSourceTable() != null) {
                    String reference = expression.getFkSourceSchema() == null ? expression.getFkSourceTable()
                        : expression.getFkSourceSchema() + "." + expression.getFkSourceTable();
                    verifyObject(context, executionContext, reference);
                    references.add(reference);
                }
                if (expression.getNewTableName() != null) {
                    verifyDefinitionObject(context, executionContext, expression.getNewTableName(), "TABLE", true);
                }
                List<String> action = tokenize(executionContext.getDataSource().getSQLDialect(), expression.toString());
                verifySchemaDestinations(context, executionContext, action);
                boolean partition = verifyPartitionTargets(context, executionContext, action);
                if (expression.getOperation() == AlterOperation.UNSPECIFIC && !partition
                    && !(action.size() > 1 && action.getFirst().equalsIgnoreCase("SET") && action.get(1).equalsIgnoreCase("SCHEMA"))) {
                    verifyDatasourceScope(context);
                }
                verifyDefinitionExpressions(context, executionContext, expression.toString(), references);
            }
        } else if (statement instanceof Truncate truncate) {
            for (var table : truncate.getTables()) {
                verifyObject(context, executionContext, table.getFullyQualifiedName());
            }
        } else if (statement instanceof RenameTableStatement rename) {
            for (var pair : rename.getTableNames()) {
                verifyObject(context, executionContext, pair.getKey().getFullyQualifiedName());
                verifyDefinitionObject(context, executionContext, pair.getValue().getFullyQualifiedName(), "TABLE", true);
            }
        } else if (statement instanceof Comment comment) {
            requireStatement(comment.getTable() != null || comment.getView() != null || comment.getColumn() != null, SQLQueryCategory.DDL);
            var table = comment.getTable() != null ? comment.getTable()
                : comment.getView() != null ? comment.getView() : comment.getColumn().getTable();
            verifyObject(context, executionContext, table.getFullyQualifiedName());
        } else if (statement instanceof RefreshMaterializedViewStatement refresh) {
            verifyObject(context, executionContext, refresh.getView().getFullyQualifiedName());
        } else if (statement instanceof AlterSystemStatement || statement instanceof AlterSession) {
            verifyDatasourceScope(context);
        }
    }

    @Override
    protected void verifyQueryText(
        @NotNull AIFunctionContext context, @NotNull DBCExecutionContext executionContext, @NotNull String queryText
    ) throws DBException {
        List<String> tokens = tokenize(executionContext.getDataSource().getSQLDialect(), queryText);
        String command = firstKeyword(tokens);
        requireStatement(Set.of("CREATE", "ALTER", "DROP", "TRUNCATE", "RENAME", "COMMENT", "REFRESH").contains(command)
            && !(command.equals("ALTER") && tokens.size() > 2 && tokens.get(1).equalsIgnoreCase("DEFAULT")
                && tokens.get(2).equalsIgnoreCase("PRIVILEGES")), SQLQueryCategory.DDL);
        if (containsKeyword(tokens, Set.of("CASCADE"))) {
            verifyDatasourceScope(context);
        }
        int start = 1;
        while (start < tokens.size() && Set.of("OR", "REPLACE", "ALTER", "TEMP", "TEMPORARY", "UNLOGGED", "UNIQUE", "MATERIALIZED", "ON")
            .contains(tokens.get(start).toUpperCase(Locale.ROOT))) {
            start++;
        }
        if (start + 1 < tokens.size() && tokens.get(start).equalsIgnoreCase("PUBLIC") && tokens.get(start + 1).equalsIgnoreCase("SYNONYM")) {
            verifyDatasourceScope(context);
            start++;
        }
        String type = start < tokens.size() ? tokens.get(start++).toUpperCase(Locale.ROOT) : "";
        if (command.equals("TRUNCATE") && !type.equals("TABLE")) {
            type = "TABLE";
            start--;
        }
        while (start < tokens.size() && Set.of("IF", "NOT", "EXISTS", "ONLY").contains(tokens.get(start).toUpperCase(Locale.ROOT))) {
            start++;
        }
        Identifier target = readIdentifier(tokens, start);
        if (target == null) {
            throw new DBException("Cannot determine DDL target");
        }
        if (!command.equals("DROP") && Set.of("FUNCTION", "PROCEDURE", "TRIGGER").contains(type)) {
            verifyDatasourceScope(context);
        }
        verifyDefinitionObject(context, executionContext, target.name(), type, command.equals("CREATE"));
        verifySchemaDestinations(context, executionContext, tokens);
        if (command.equals("ALTER")) {
            verifyPartitionTargets(context, executionContext, tokens.subList(target.end(), tokens.size()));
        }
        if (command.equals("DROP") || command.equals("TRUNCATE")) {
            int end = target.end();
            while (end < tokens.size() && tokens.get(end).equals(",")) {
                Identifier extra = readIdentifier(tokens, end + 1);
                if (extra == null) {
                    throw new DBException("Cannot determine DDL target");
                }
                verifyDefinitionObject(context, executionContext, extra.name(), type, false);
                end = extra.end();
            }
        }
        // TODO: Include PARTITION OF parents in DDL dependency checks.
        Set<String> prefixes = new HashSet<>(Set.of("FROM", "JOIN", "REFERENCES"));
        if (type.equals("TABLE") && command.equals("CREATE")) {
            prefixes.add("LIKE");
        }
        if (type.equals("INDEX") || type.equals("TRIGGER")) {
            prefixes.add("ON");
        }
        if (type.equals("SYNONYM")) {
            prefixes.add("FOR");
        }
        for (String source : findTextObjects(tokens, prefixes)) {
            if (!source.equals(target.name())) {
                verifyObject(context, executionContext, source);
            }
        }
        verifyTextRoutines(context, executionContext, tokens, Set.of(target.name()));
    }

    private void verifySchemaDestinations(
        @NotNull AIFunctionContext context, @NotNull DBCExecutionContext executionContext, @NotNull List<String> tokens
    ) throws DBException {
        for (int i = 0; i + 1 < tokens.size(); i++) {
            if (tokens.get(i).equalsIgnoreCase("SET") && tokens.get(i + 1).equalsIgnoreCase("SCHEMA")) {
                Identifier schema = readIdentifier(tokens, i + 2);
                if (schema == null) {
                    throw new DBException("Cannot determine destination schema");
                }
                verifyDefinitionObject(context, executionContext, schema.name(), "SCHEMA", false);
            }
        }
    }

    private void verifyDefinitionExpressions(
        @NotNull AIFunctionContext context,
        @NotNull DBCExecutionContext executionContext,
        @NotNull String expression,
        @NotNull Set<String> ignoredNames
    ) throws DBException {
        // Defaults, generated expressions, and check constraints are retained as raw specifications by JSQLParser.
        List<String> tokens = tokenize(executionContext.getDataSource().getSQLDialect(), expression);
        verifyTextRoutines(context, executionContext, tokens, ignoredNames);
        for (String source : findTextObjects(tokens, Set.of("FROM", "JOIN"))) {
            verifyObject(context, executionContext, source);
        }
    }

    private boolean verifyPartitionTargets(
        @NotNull AIFunctionContext context, @NotNull DBCExecutionContext executionContext, @NotNull List<String> action
    ) throws DBException {
        String command = firstKeyword(action);
        int start = -1;
        if (Set.of("ATTACH", "DETACH").contains(command) && action.size() > 1 && action.get(1).equalsIgnoreCase("PARTITION")) {
            start = 2;
        } else if (command.equals("EXCHANGE") || command.equals("SWITCH")) {
            for (int i = 1; i < action.size(); i++) {
                if (command.equals("SWITCH") && action.get(i).equalsIgnoreCase("TO")) {
                    start = i + 1;
                    break;
                }
                if (command.equals("EXCHANGE") && i + 1 < action.size()
                    && action.get(i).equalsIgnoreCase("WITH") && action.get(i + 1).equalsIgnoreCase("TABLE")) {
                    start = i + 2;
                    break;
                }
            }
        } else {
            return false;
        }
        Identifier target = start < 0 ? null : readIdentifier(action, start);
        if (target == null) {
            throw new DBException("Cannot determine the referenced partition table");
        }
        verifyObject(context, executionContext, target.name());
        return true;
    }
}
