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
package org.jkiss.dbeaver.ext.postgresql.sql;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.postgresql.model.PostgreDataSource;
import org.jkiss.dbeaver.ext.postgresql.model.PostgreDatabase;
import org.jkiss.dbeaver.ext.postgresql.model.PostgreExecutionContext;
import org.jkiss.dbeaver.model.qm.QMUtils;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLControlCommand;
import org.jkiss.dbeaver.model.sql.SQLControlCommandHandler;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLControlResult;
import org.jkiss.dbeaver.model.sql.SQLScriptContext;
import org.jkiss.dbeaver.model.sql.eval.ScriptVariablesResolver;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.utils.CommonUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Handles the psql meta-command {@code \connect dbname} (or {@code \c dbname}):
 * switches the editor's connection to another database of the same server.
 * <p>
 * Only the database can be changed. User, host and port always come from the connection settings,
 * so these psql arguments must be omitted or given as {@code -}.
 */
public class PostgreCommandConnect implements SQLControlCommandHandler {

    private static final String REUSE_PREVIOUS_OPTION = "-reuse-previous=";
    private static final String KEEP_PREVIOUS_VALUE = "-";
    private static final String[] CONNECTION_URI_PREFIXES = {"postgresql://", "postgres://"};
    private static final String STATEMENT_DELIMITER = SQLConstants.DEFAULT_STATEMENT_DELIMITER;

    @NotNull
    @Override
    public SQLControlResult handleCommand(
        @NotNull DBRProgressMonitor monitor,
        @NotNull SQLControlCommand command,
        @NotNull SQLScriptContext scriptContext
    ) throws DBException {
        if (!(scriptContext.getExecutionContext() instanceof PostgreExecutionContext context)) {
            throw new DBException(command.getCommand() + " is supported for PostgreSQL connections only");
        }
        String parameter = GeneralUtils.replaceVariables(
            CommonUtils.notEmpty(command.getParameter()),
            new ScriptVariablesResolver(scriptContext),
            true
        );
        String databaseName = getDatabaseName(parameter);
        if (databaseName == null || databaseName.equals(context.getDefaultCatalog().getName())) {
            // psql would reconnect to the same database: the editor is already connected to it
            return SQLControlResult.success();
        }
        if (!context.isIsolatedContext()) {
            throw new DBException(
                "Can't switch the database: the editor shares its connection with other editors. " +
                    "Enable 'Open separate connection for each editor' in the SQL Editor preferences or connection settings.");
        }
        if (QMUtils.isTransactionActive(context)) {
            throw new DBException(
                "Can't switch the database while a transaction is in progress. Commit or roll it back first.");
        }

        PostgreDataSource dataSource = context.getDataSource();
        PostgreDatabase database = dataSource.findDatabase(monitor, databaseName);
        if (database == null) {
            String message = "Database '" + databaseName + "' not found";
            if (!dataSource.isShowAllDatabases()) {
                message += ". Enable 'Show all databases' in the connection settings to switch between databases.";
            }
            throw new DBException(message);
        }
        context.setDefaultCatalog(monitor, database, null);
        return SQLControlResult.success();
    }

    /**
     * Returns the database name from psql's {@code [-reuse-previous=on|off] [dbname [username] [host] [port]]},
     * or null if the database is not changed (no name, or {@code -}).
     */
    @Nullable
    static String getDatabaseName(@NotNull String parameter) throws DBException {
        parameter = parameter.strip();
        if (parameter.endsWith(STATEMENT_DELIMITER)) {
            // Tolerate "\c mydb;" written out of SQL habit (psql would take the semicolon as part of the name)
            parameter = parameter.substring(0, parameter.length() - STATEMENT_DELIMITER.length());
        }
        List<String> arguments = parseArguments(parameter);
        if (!arguments.isEmpty() && arguments.getFirst().startsWith(REUSE_PREVIOUS_OPTION)) {
            arguments.removeFirst();
        }
        for (int i = 1; i < arguments.size(); i++) {
            if (!KEEP_PREVIOUS_VALUE.equals(arguments.get(i))) {
                throw new DBException(
                    "Only the database can be changed. User, host and port are taken from the connection settings.");
            }
        }
        if (arguments.isEmpty() || KEEP_PREVIOUS_VALUE.equals(arguments.getFirst())) {
            return null;
        }
        String databaseName = arguments.getFirst();
        if (databaseName.contains("=") || isConnectionUri(databaseName)) {
            throw new DBException("Connection strings are not supported. Give the database name only.");
        }
        return databaseName;
    }

    /**
     * Splits psql meta-command arguments by whitespace.
     * Single or double quotes keep whitespace inside an argument, a doubled quote stands for the quote itself.
     */
    @NotNull
    static List<String> parseArguments(@NotNull String parameter) {
        List<String> arguments = new ArrayList<>();
        StringBuilder argument = null;
        char quote = 0;
        for (int i = 0; i < parameter.length(); i++) {
            char c = parameter.charAt(i);
            if (quote != 0) {
                if (c != quote) {
                    argument.append(c);
                } else if (i + 1 < parameter.length() && parameter.charAt(i + 1) == quote) {
                    argument.append(c);
                    i++;
                } else {
                    quote = 0;
                }
            } else if (Character.isWhitespace(c)) {
                if (argument != null) {
                    arguments.add(argument.toString());
                    argument = null;
                }
            } else {
                if (argument == null) {
                    argument = new StringBuilder();
                }
                if (c == '\'' || c == '"') {
                    quote = c;
                } else {
                    argument.append(c);
                }
            }
        }
        if (argument != null) {
            arguments.add(argument.toString());
        }
        return arguments;
    }

    private static boolean isConnectionUri(@NotNull String argument) {
        for (String prefix : CONNECTION_URI_PREFIXES) {
            if (argument.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
