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
import org.jkiss.dbeaver.model.DBPDataSourcePermission;
import org.jkiss.dbeaver.model.ai.AIFunctionContext;
import org.jkiss.dbeaver.model.ai.AIFunctionResult;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.impl.struct.RelationalObjectType;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.SQLObjectOperation;
import org.jkiss.dbeaver.model.sql.SQLQueryCategory;
import org.jkiss.dbeaver.model.sql.semantics.SQLObjectOperationRecognizer;
import org.jkiss.dbeaver.model.stm.STMTreeNode;
import org.jkiss.dbeaver.model.struct.DBSObjectType;

import java.util.Map;

public class ExecuteDDLFunction extends ExecuteSQLFunction {

    public ExecuteDDLFunction() {
        super(SQLQueryCategory.DDL);
    }

    @NotNull
    @Override
    public AIFunctionResult callFunction(@NotNull AIFunctionContext context, @NotNull Map<String, Object> parameters) throws DBException {
        checkConnectionPermission(context, DBPDataSourcePermission.PERMISSION_EDIT_METADATA);
        return completionResult(executeQueries(context, parameters, null, 0));
    }

    @Override
    void verifyStatement(
        @NotNull AIFunctionContext context, @NotNull DBCExecutionContext executionContext, @NotNull AIParsedQuery query
    ) throws DBException {
        var operations = SQLObjectOperationRecognizer.recognizeTree(query.tree());
        if (operations.isEmpty()) {
            throw AIParsedQuery.cannotVerify(query.syntax().getDialect());
        }
        for (int i = 0; i < operations.size(); i++) {
            SQLObjectOperation operation = operations.get(i);
            if (operation.qualifiedNameParts().isEmpty()) {
                throw AIParsedQuery.cannotVerify(query.syntax().getDialect());
            }
            DBSObjectType type = switch (operation.objectKind()) {
                case TABLE -> RelationalObjectType.TYPE_TABLE;
                case VIEW -> RelationalObjectType.TYPE_VIEW;
                case INDEX -> RelationalObjectType.TYPE_INDEX;
                case SCHEMA -> RelationalObjectType.TYPE_SCHEMA;
                case DATABASE, CATALOG -> RelationalObjectType.TYPE_CATALOG;
                case FUNCTION, PROCEDURE -> RelationalObjectType.TYPE_PROCEDURE;
                case SEQUENCE -> RelationalObjectType.TYPE_SEQUENCE;
                case SYNONYM -> RelationalObjectType.TYPE_SYNONYM;
                case OTHER -> throw AIParsedQuery.cannotVerify(query.syntax().getDialect());
            };
            // RENAME returns source/destination pairs, SET SCHEMA returns the old and new names.
            boolean creation = switch (operation.operation()) {
                case CREATE -> true;
                case RENAME -> i % 2 == 1;
                case ALTER -> i > 0;
                case DROP -> false;
            };
            verifyDefinitionObject(context, executionContext, String.join(".", operation.qualifiedNameParts()), type, creation);
        }
        super.verifyStatement(context, executionContext, query);
    }

    @Override
    protected void verifySyntaxNode(
        @NotNull AIFunctionContext context, @NotNull DBCExecutionContext executionContext, @NotNull STMTreeNode node
    ) throws DBException {
        if (node instanceof SQLStandardParser.DropBehaviourContext drop && drop.CASCADE() != null
            || node instanceof SQLStandardParser.ReferentialActionContext action && action.CASCADE() != null) {
            verifyDatasourceScope(context);
        }
        if (node instanceof SQLStandardParser.AlterContainerStatementContext alter) {
            var rename = alter.alterContainerAction().renameContainerAction();
            if (rename != null) {
                DBSObjectType type = alter.alterContainerKind().SCHEMA() != null
                    ? RelationalObjectType.TYPE_SCHEMA : RelationalObjectType.TYPE_CATALOG;
                verifyDefinitionObject(context, executionContext, rename.qualifiedName().getText(), type, true);
            }
        } else if (node instanceof SQLStandardParser.SetTableSchemaActionContext move) {
            verifyDefinitionObject(context, executionContext, move.schemaName().getText(), RelationalObjectType.TYPE_SCHEMA, false);
        }
    }
}
