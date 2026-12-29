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
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.lsm.sql.impl.syntax.SQLStandardParser;
import org.jkiss.dbeaver.model.sql.SQLQueryCategory;

import java.util.Locale;
import java.util.Map;

public class ExecuteDCLFunction extends ExecuteSQLFunction {

    public ExecuteDCLFunction() {
        super(SQLQueryCategory.DCL);
    }

    @NotNull
    @Override
    public AIFunctionResult callFunction(@NotNull AIFunctionContext context, @NotNull Map<String, Object> parameters) throws DBException {
        return completionResult(executeQueries(context, parameters, null, 0));
    }

    @Override
    void verifyStatement(
        @NotNull AIFunctionContext context, @NotNull DBCExecutionContext executionContext, @NotNull AIParsedQuery query
    ) throws DBException {
        var privileges = switch (query.statement()) {
            case SQLStandardParser.GrantStatementContext grant -> grant.objectPrivileges();
            case SQLStandardParser.RevokeStatementContext revoke -> {
                if (revoke.dropBehaviour() != null && revoke.dropBehaviour().CASCADE() != null) {
                    verifyDatasourceScope(context);
                }
                yield revoke.objectPrivileges();
            }
            default -> null;
        };
        if (privileges == null) {
            // Role membership and session authorization aren't limited to individual objects.
            verifyDatasourceScope(context);
            return;
        }
        String type = privileges.privilegeObjectKind() != null
            ? privileges.privilegeObjectKind().getText().toUpperCase(Locale.ROOT)
            : privileges.privilege().stream().anyMatch(p -> p.EXECUTE() != null) ? "PROCEDURE" : "OBJECT";
        for (var target : privileges.privilegeTarget()) {
            String name = target.qualifiedName().getText();
            if (target.Asterisk() == null) {
                verifyDefinitionObject(context, executionContext, name, type, false);
            } else if (name.contains("%") || name.contains("_")) {
                verifyDatasourceScope(context);
            } else {
                verifyDefinitionObject(context, executionContext, name, "SCHEMA", false);
            }
        }
    }
}
