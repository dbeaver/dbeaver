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

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.ai.AIFunctionContext;
import org.jkiss.dbeaver.model.ai.AIFunctionResult;
import org.jkiss.dbeaver.model.ai.utils.AIDataExportUtils;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.SQLQueryCategory;
import org.jkiss.dbeaver.model.sql.parser.SQLScriptParser;
import org.jkiss.utils.CommonUtils;

import java.math.BigDecimal;
import java.util.Map;

public class ExecuteDQLFunction extends ExecuteSQLFunction {
    public static final String MAX_ROWS_PARAM = "maxRows";
    public static final String FORMAT_PARAM = "format";
    private static final int DEFAULT_MAX_ROWS = 10;

    public ExecuteDQLFunction() {
        super(SQLQueryCategory.DQL);
    }

    @NotNull
    @Override
    public AIFunctionResult callFunction(@NotNull AIFunctionContext context, @NotNull Map<String, Object> parameters) throws DBException {
        int maxRows = parseMaxRows(parameters);
        ExecutionResult result = executeQueries(context, parameters,
            AIDataExportUtils.getProcessor(CommonUtils.toString(parameters.get(FORMAT_PARAM), "csv")),
            maxRows);
        return new AIFunctionResult(getResultType(), result.output());
    }

    /** Validates the single result set used as a data transfer source without executing the query. */
    public void verifyExportQuery(
        @NotNull AIFunctionContext context,
        @NotNull DBCExecutionContext executionContext,
        @NotNull SQLQuery query
    ) throws DBException {
        var dataSource = executionContext.getDataSource();
        rejectExecutableCommentMarkers(dataSource.getSQLDialect(), query.getText());
        var statements = SQLScriptParser.parseScript(dataSource, query.getText());
        if (statements.size() != 1 || !(statements.getFirst() instanceof SQLQuery statement)) {
            throw new RejectedQueryException("A single SQL statement is required");
        }
        verifyQuery(context, executionContext, statement);
    }

    @Override
    void verifyStatement(
        @NotNull AIFunctionContext context, @NotNull DBCExecutionContext executionContext, @NotNull AIParsedQuery query
    ) throws DBException {
        if (query.statement() instanceof SQLStandardParser.ShowStatementContext show && show.tableName() == null) {
            verifyDatasourceScope(context);
        }
        super.verifyStatement(context, executionContext, query);
    }

    int parseMaxRows(@NotNull Map<String, Object> parameters) throws DBException {
        if (!parameters.containsKey(MAX_ROWS_PARAM)) {
            return DEFAULT_MAX_ROWS;
        }
        try {
            Object value = parameters.get(MAX_ROWS_PARAM);
            int maxRows = value instanceof Number number
                ? new BigDecimal(number.toString()).intValueExact()
                : Integer.parseInt(String.valueOf(value));
            if (maxRows <= 0) {
                throw new DBException("Maximum row count must be greater than zero");
            }
            return maxRows;
        } catch (NumberFormatException | ArithmeticException e) {
            throw new DBException("Parameter '" + MAX_ROWS_PARAM + "' must be a valid integer", e);
        }
    }
}
