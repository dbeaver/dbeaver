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
package org.jkiss.dbeaver.ext.mssql.model;

import net.sf.jsqlparser.expression.NextValExpression;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.select.PlainSelect;
import net.sf.jsqlparser.statement.select.TableFunction;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.mssql.SQLServerUtils;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.impl.sql.QueryTransformerTop;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.parser.SQLSemanticProcessor;

import java.sql.SQLException;

public class SQLServerQueryTransformerTop extends QueryTransformerTop {
    private static final Log log = Log.getLog(SQLServerQueryTransformerTop.class);

    /**
     * SET ROWCOUNT also limits DML inside multi-statement table-valued functions.
     * Clustered columnstore tables do not support scrollable result sets.
     */
    @Override
    public boolean isForceTransform(@NotNull DBCSession session, @NotNull SQLQuery query) {
        if (!(session.getDataSource() instanceof SQLServerDataSource dataSource)) {
            return false;
        }
        try {
            Statement statement = SQLSemanticProcessor.parseQuery(dataSource.getSQLDialect(), query.getText());
            if (statement instanceof PlainSelect select && select.getFromItem() instanceof TableFunction) {
                return true;
            }
        } catch (DBException e) {
            log.debug("Could not parse query to check for table-valued function", e);
        }
        try {
            SQLServerTableBase table = SQLServerUtils.getTableFromQuery(session, query, dataSource);
            return table != null && table.isClustered(session.getProgressMonitor());
        } catch (DBException | SQLException e) {
            log.debug("Could not resolve table to check for a clustered columnstore index", e);
            return false;
        }
    }

    @Override
    public boolean isStatementLimitApplicable(@NotNull DBCSession session, @NotNull SQLQuery query) {
        try {
            Statement statement = SQLSemanticProcessor.parseQuery(session.getDataSource().getSQLDialect(), query.getText());
            if (statement instanceof PlainSelect select && select.getFromItem() == null) {
                return select.getSelectItems().stream().noneMatch(item -> item.getExpression() instanceof NextValExpression);
            }
        } catch (DBCException e) {
            log.debug("Could not parse query to check for a sequence expression", e);
        }
        return true;
    }
}
