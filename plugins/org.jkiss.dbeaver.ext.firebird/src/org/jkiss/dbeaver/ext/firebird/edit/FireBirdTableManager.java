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
package org.jkiss.dbeaver.ext.firebird.edit;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdSQLDialect;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdTableColumn;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdTableForeignKey;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdTableIndex;
import org.jkiss.dbeaver.ext.generic.edit.GenericTableManager;
import org.jkiss.dbeaver.ext.generic.model.GenericTableBase;
import org.jkiss.dbeaver.ext.generic.model.GenericUniqueKey;
import org.jkiss.dbeaver.model.DBPScriptObject;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.impl.edit.SQLDatabasePersistAction;
import org.jkiss.dbeaver.model.messages.ModelMessages;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.utils.CommonUtils;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class FireBirdTableManager extends GenericTableManager {
    private static final Class<? extends DBSObject>[] CHILD_TYPES = CommonUtils.array(
        FireBirdTableColumn.class,
        GenericUniqueKey.class,
        FireBirdTableForeignKey.class,
        FireBirdTableIndex.class
    );

    @NotNull
    @Override
    public Class<? extends DBSObject>[] getChildTypes() {
        return CHILD_TYPES;
    }

    @Override
    protected void addStructObjectCreateActions(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext executionContext,
        @NotNull List<DBEPersistAction> actions,
        @NotNull StructCreateCommand command,
        @NotNull Map<String, Object> options
    ) throws DBException {
        GenericTableBase table = command.getObject();
        Map<String, Object> ddlOptions = new HashMap<>(options);
        String name = DBUtils.getEntityScriptName(table, ddlOptions);
        StringBuilder ddl = new StringBuilder(beginCreateTableStatement(monitor, table, name, ddlOptions));
        boolean compact = isCompact(ddlOptions);
        String delimiter = getDelimiter(ddlOptions);
        int previousStart = -1;
        Collection<NestedObjectCommand> children = getNestedOrderedCommands(command);
        for (NestedObjectCommand<?, ?> child : children) {
            if (child.getObject() == table || excludeFromDDL(child, children)) {
                continue;
            }
            ddlOptions.put(DBPScriptObject.OPTION_COMPOSITE_OBJECT, table);
            String declaration = child.getNestedDeclaration(monitor, table, ddlOptions);
            ddlOptions.remove(DBPScriptObject.OPTION_COMPOSITE_OBJECT);
            if (CommonUtils.isEmpty(declaration)) {
                DBEPersistAction[] separateActions = child.getPersistActions(monitor, executionContext, ddlOptions);
                if (separateActions != null) {
                    Collections.addAll(actions, separateActions);
                }
                continue;
            }

            if (previousStart >= 0) {
                if (compact) {
                    ddl.append(',');
                } else {
                    appendDeclarationSeparator(ddl, previousStart);
                    ddl.append(delimiter);
                }
            }
            previousStart = ddl.length();
            ddl.append(compact ? ' ' : '\t');
            ddl.append(compact ? FireBirdSQLDialect.removeLineComments(declaration) : declaration);
        }
        if (!compact) {
            ddl.append(delimiter);
        }
        ddl.append(')');
        appendTableModifiers(monitor, table, command, ddl, false, ddlOptions);
        actions.add(0, new SQLDatabasePersistAction(ModelMessages.model_jdbc_create_new_table, ddl.toString()));
    }

    // Only a trailing comment belongs after the comma. A CHECK can contain comments before its closing parenthesis.
    private static void appendDeclarationSeparator(@NotNull StringBuilder ddl, int start) {
        int comment = FireBirdSQLDialect.findTrailingComment(ddl.substring(start));
        int end = comment < 0 ? ddl.length() : start + comment;
        while (end > start && Character.isWhitespace(ddl.charAt(end - 1))) {
            end--;
        }
        if (end > start && ddl.charAt(end - 1) != ',') {
            ddl.insert(end, ',');
        }
    }
}
