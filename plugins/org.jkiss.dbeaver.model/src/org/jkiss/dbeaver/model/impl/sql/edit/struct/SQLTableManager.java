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
package org.jkiss.dbeaver.model.impl.sql.edit.struct;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPScriptObject;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.edit.DBERegistry;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.impl.edit.SQLDatabasePersistAction;
import org.jkiss.dbeaver.model.impl.edit.SQLDatabasePersistActionComment;
import org.jkiss.dbeaver.model.impl.sql.edit.SQLObjectEditor;
import org.jkiss.dbeaver.model.impl.sql.edit.SQLStructEditor;
import org.jkiss.dbeaver.model.messages.ModelMessages;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.struct.*;
import org.jkiss.dbeaver.model.struct.rdb.*;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.utils.CommonUtils;

import java.util.*;

/**
 * JDBC table manager
 */
public abstract class SQLTableManager<OBJECT_TYPE extends DBSEntity, CONTAINER_TYPE extends DBSObjectContainer>
    extends SQLStructEditor<OBJECT_TYPE, CONTAINER_TYPE>
{

    public static final String BASE_TABLE_NAME = "NewTable"; //$NON-NLS-1$
    public static final String BASE_VIEW_NAME = "NewView"; //$NON-NLS-1$
    public static final String BASE_MATERIALIZED_VIEW_NAME = "NewMView"; //$NON-NLS-1$

    @Override
    public long getMakerOptions(@NotNull DBPDataSource dataSource) {
        long options = FEATURE_EDITOR_ON_CREATE;
        {
            if (dataSource.getSQLDialect().supportsTableDropCascade()) {
                options |= FEATURE_DELETE_CASCADE;
            }
        }
        return options;
    }

    protected String beginCreateTableStatement(
        @NotNull DBRProgressMonitor monitor,
        @NotNull OBJECT_TYPE table,
        @NotNull String tableName,
        @NotNull Map<String, Object> options) throws DBException {

        String queryPart = "CREATE " + getCreateTableType(table) + " " + tableName + " (";  //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
        if (!isCompact(options)) {
            queryPart += GeneralUtils.getDefaultLineSeparator();
        }

        return queryPart;
    }

    protected boolean hasAttrDeclarations(OBJECT_TYPE table) {
        return true;
    }

    @Override
    protected void addStructObjectCreateActions(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext executionContext,
        @NotNull List<DBEPersistAction> actions,
        @NotNull StructCreateCommand command,
        @NotNull Map<String, Object> options
    ) throws DBException {
        // Make options modifiable
        options = new HashMap<>(options);

        final OBJECT_TYPE table = command.getObject();
        final boolean isCompact = isCompact(options);


        final NestedObjectCommand<?, ?> tableProps = command.getObjectCommands().get(table);
        if (tableProps == null) {
            log.warn("Object change command not found"); //$NON-NLS-1$
            return;
        }
        final String tableName = DBUtils.getEntityScriptName(table, options);

        final SQLDialect sqlDialect = SQLUtils.getDialectFromObject(table);
        final String lineSeparator = GeneralUtils.getDefaultLineSeparator();
        StringBuilder createQuery = new StringBuilder(100);
        createQuery.append(beginCreateTableStatement(monitor, table, tableName, options));
        boolean hasNestedDeclarations = false;
        int lastComment = 0;
        final Collection<NestedObjectCommand> orderedCommands = getNestedOrderedCommands(command);
        for (NestedObjectCommand<?, ?> nestedCommand : orderedCommands) {
            if (nestedCommand.getObject() == table) {
                continue;
            }
            if (excludeFromDDL(nestedCommand, orderedCommands)) {
                continue;
            }
            options.put(DBPScriptObject.OPTION_COMPOSITE_OBJECT, table);
            String nestedDeclaration = nestedCommand.getNestedDeclaration(monitor, table, options);
            options.remove(DBPScriptObject.OPTION_COMPOSITE_OBJECT);
            if (!CommonUtils.isEmpty(nestedDeclaration)) {

                if (isCompact) {
                    nestedDeclaration = removeLineComments(nestedDeclaration, sqlDialect);
                }

                if (hasNestedDeclarations) {
                    if (!isCompact) {
                        // Check for embedded comment
                        lastComment = appendCommaBeforeLastComment(createQuery, sqlDialect, lastComment);
                        createQuery.append(lineSeparator);
                    } else {
                        createQuery.append(","); //$NON-NLS-1$
                    }
                }

                // Insert nested declaration
                if (!hasNestedDeclarations && !hasAttrDeclarations(table)) {
                    createQuery.append('(');
                    if (isCompact) {
                        createQuery.append(" ");
                    } else {
                        createQuery.append(lineSeparator).append('\t');
                    }
                } else {
                    createQuery.append(isCompact ? " " : "\t");
                }
                createQuery.append(nestedDeclaration); //$NON-NLS-1$
                hasNestedDeclarations = true;
            } else {
                // This command should be executed separately
                final DBEPersistAction[] nestedActions = nestedCommand.getPersistActions(monitor, executionContext, options);
                if (nestedActions != null) {
                    Collections.addAll(actions, nestedActions);
                }
            }
        }
        if (hasAttrDeclarations(table) || hasNestedDeclarations) {
            if (!isCompact) {
                createQuery.append(lineSeparator);
            }
            createQuery.append(")"); //$NON-NLS-1$
        }
        appendTableModifiers(monitor, table, tableProps, createQuery, false, options);
        actions.add(0, new SQLDatabasePersistAction(ModelMessages.model_jdbc_create_new_table, createQuery.toString()));
    }

    @Override
    protected boolean isIncludeChildObjectReference(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBSObject childObject
    ) throws DBException {
        if (childObject instanceof DBSTableIndex) {
            return isIncludeIndexInDDL(monitor, (DBSTableIndex) childObject);
        }
        return super.isIncludeChildObjectReference(monitor, childObject);
    }

    protected String getCreateTableType(OBJECT_TYPE table) {
        return DBUtils.isView(table) ? "VIEW" : "TABLE";//$NON-NLS-1$ //$NON-NLS-2$
    }

    protected String getDropTableType(OBJECT_TYPE table) {
        return getCreateTableType(table);
    }

    protected boolean excludeFromDDL(
        @NotNull NestedObjectCommand command,
        @NotNull Collection<NestedObjectCommand> orderedCommands
    ) {
        return false;
    }

    @Override
    protected void addObjectDeleteActions(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext executionContext,
        @NotNull List<DBEPersistAction> actions,
        @NotNull ObjectDeleteCommand command,
        @NotNull Map<String, Object> options
    ) {
        OBJECT_TYPE object = command.getObject();
        final String tableName = DBUtils.getEntityScriptName(object, options);
        actions.add(
            new SQLDatabasePersistAction(
                ModelMessages.model_jdbc_drop_table,
                "DROP " + getDropTableType(object) +  //$NON-NLS-2$
                " " + tableName + //$NON-NLS-2$
                (!DBUtils.isView(object) && CommonUtils.getOption(options, OPTION_DELETE_CASCADE) ? " CASCADE" : "") //$NON-NLS-2$
            )
        );
    }

    protected void appendTableModifiers(
        @NotNull DBRProgressMonitor monitor,
        @NotNull OBJECT_TYPE table,
        @NotNull NestedObjectCommand tableProps,
        @NotNull StringBuilder ddl,
        boolean alter,
        @NotNull Map<String, Object> options
    ) throws DBException {

    }

    @NotNull
    protected String getBaseObjectName() {
        return BASE_TABLE_NAME;
    }

    @NotNull
    public DBEPersistAction[] getTableDDL(
        @NotNull DBRProgressMonitor monitor,
        @NotNull OBJECT_TYPE table,
        @NotNull Map<String, Object> options
    ) throws DBException {
        return getTableDDL(monitor, table, options, null);
    }

    @NotNull
    public DBEPersistAction[] getTableDDL(
        @NotNull DBRProgressMonitor monitor,
        @NotNull OBJECT_TYPE table,
        @NotNull Map<String, Object> options,
        @Nullable DBSObjectDDLFilter filter
    ) throws DBException {
        if (filter != null && !filter.includeObject(monitor, table)) {
            return new DBEPersistAction[0];
        }
        if (filter != null) {
            options = new HashMap<>(options);
            options.put(DBPScriptObject.OPTION_DDL_OBJECT_FILTER, filter);
        }

        List<DBEPersistAction> actions = new ArrayList<>();

        final DBERegistry editorsRegistry = DBWorkbench.getPlatform().getEditorsRegistry();
        SQLObjectEditor<DBSEntityAttribute, OBJECT_TYPE> tcm = getObjectEditor(editorsRegistry, DBSEntityAttribute.class);
        /*
         * FIXME: We have a pretty major problem with inheritance and managers
         * FIXME: we search for constraint manager by class which is also a parent
         * FIXME: for indexes and foreign keys this may lead to incorrect manager provided for key
         * Temporary workaround - provide primary key before indexes and foreign keys in getChildTypes
         */
        SQLObjectEditor<DBSEntityConstraint, OBJECT_TYPE> pkm = getObjectEditor(editorsRegistry, DBSEntityConstraint.class);
        SQLObjectEditor<DBSTableForeignKey, OBJECT_TYPE> fkm = getObjectEditor(editorsRegistry, DBSTableForeignKey.class);
        SQLObjectEditor<DBSTableIndex, OBJECT_TYPE> im = getObjectEditor(editorsRegistry, DBSTableIndex.class);
        SQLObjectEditor<DBSTableCheckConstraint, OBJECT_TYPE> ccm = getObjectEditor(editorsRegistry, DBSTableCheckConstraint.class);

        DBCExecutionContext executionContext = DBUtils.getDefaultContext(table, true);

        if (CommonUtils.getOption(options, DBPScriptObject.OPTION_DDL_ONLY_FOREIGN_KEYS)) {
            if (fkm != null) {
                // Create only foreign keys
                try {
                    for (DBSEntityAssociation foreignKey : CommonUtils.safeCollection(table.getAssociations(monitor))) {
                        if (!(foreignKey instanceof DBSTableForeignKey) ||
                            skipObject(foreignKey) || filter != null && !filter.includeObject(monitor, foreignKey)) {
                            continue;
                        }
                        DBEPersistAction[] cmdActions = fkm.makeCreateCommand((DBSTableForeignKey) foreignKey, options)
                            .getPersistActions(monitor, executionContext, options);
                        if (cmdActions != null) {
                            Collections.addAll(actions, cmdActions);
                        }
                    }
                } catch (DBException e) {
                    // Ignore primary keys
                    log.debug(e);
                }
            }
            return actions.toArray(new DBEPersistAction[0]);
        }

        if (table.isPersisted() &&
            isIncludeDropInDDL(table) &&
            !CommonUtils.getOption(options, DBPScriptObject.OPTION_SKIP_DROPS)
        ) {
            actions.add(new SQLDatabasePersistActionComment(table.getDataSource(), "Drop table"));
            for (DBEPersistAction delAction : new ObjectDeleteCommand(table, ModelMessages.model_jdbc_delete_object).getPersistActions(monitor, executionContext, options)) {
                String script = delAction.getScript();
                String delimiter = SQLUtils.getScriptLineDelimiter(SQLUtils.getDialectFromObject(table));
                if (!script.endsWith(delimiter)) {
                    script += delimiter;
                }
                actions.add(
                    new SQLDatabasePersistActionComment(
                        table.getDataSource(),
                        script));
            }
        }

        StructCreateCommand command = makeCreateCommand(table, options);
        if (tcm != null) {
            // Aggregate nested column, constraint and index commands
            for (DBSEntityAttribute column : CommonUtils.safeCollection(table.getAttributes(monitor))) {
                if (skipObject(column) || filter != null && !filter.includeObject(monitor, column)) {
                    // Do not include hidden (pseudo?) and inherited columns in DDL
                    continue;
                }
                command.aggregateCommand(tcm.makeCreateCommand(column, options));
            }
        }
        if (pkm != null && !CommonUtils.getOption(options, DBPScriptObject.OPTION_SKIP_UNIQUE_KEYS)) {
            try {
                for (DBSEntityConstraint constraint : CommonUtils.safeCollection(table.getConstraints(monitor))) {
                    if (!isIncludeConstraintInDDL(monitor, constraint)
                        || filter != null && !filter.includeObject(monitor, constraint)) {
                        continue;
                    }
                    command.aggregateCommand(pkm.makeCreateCommand(constraint, options));
                }
            } catch (DBException e) {
                // Ignore primary keys
                log.debug(e);
            }
        }
        if (ccm != null) {
            try {
                if (table instanceof DBSCheckConstraintContainer container) {
                    for (DBSTableCheckConstraint constraint : CommonUtils.safeCollection(container.getCheckConstraints(monitor))) {
                        if (skipObject(constraint) || filter != null && !filter.includeObject(monitor, constraint)) {
                            continue;
                        }
                        command.aggregateCommand(ccm.makeCreateCommand(constraint, options));
                    }
                }
            } catch (DBException e) {
                // Ignore check constraints
                log.debug(e);
            }
        }
        if (fkm != null && !CommonUtils.getOption(options, DBPScriptObject.OPTION_DDL_SKIP_FOREIGN_KEYS)) {
            try {
                for (DBSEntityAssociation foreignKey : CommonUtils.safeCollection(table.getAssociations(monitor))) {
                    if (!(foreignKey instanceof DBSTableForeignKey) || skipObject(foreignKey)
                        || filter != null && !filter.includeObject(monitor, foreignKey)) {
                        continue;
                    }
                    command.aggregateCommand(fkm.makeCreateCommand((DBSTableForeignKey) foreignKey, options));
                }
            } catch (DBException e) {
                // Ignore foreign keys
                log.debug(e);
            }
        }
        if (im != null && table instanceof DBSTable && !CommonUtils.getOption(options, DBPScriptObject.OPTION_SKIP_INDEXES)) {
            try {
                for (DBSTableIndex index : CommonUtils.safeCollection(((DBSTable) table).getIndexes(monitor))) {
                    if (!isIncludeIndexInDDL(monitor, index) || filter != null && !filter.includeObject(monitor, index)) {
                        continue;
                    }
                    command.aggregateCommand(im.makeCreateCommand(index, options));
                }
            } catch (DBException e) {
                // Ignore indexes
                log.debug(e);
            }
        }
        addExtraDDLCommands(monitor, table, options, command);
        Collections.addAll(actions, command.getPersistActions(monitor, executionContext, options));

        return actions.toArray(new DBEPersistAction[0]);
    }

    private boolean skipObject(Object object) {
        return DBUtils.isHiddenObject(object) || DBUtils.isInheritedObject(object);
    }

    protected void addExtraDDLCommands(DBRProgressMonitor monitor, OBJECT_TYPE table, Map<String, Object> options, StructCreateCommand createCommand) {

    }

    protected boolean isIncludeConstraintInDDL(DBRProgressMonitor monitor, DBSEntityConstraint constraint) {
        return !skipObject(constraint);
    }

    protected boolean isIncludeIndexInDDL(DBRProgressMonitor monitor, DBSTableIndex index) throws DBException {
        return !DBUtils.isHiddenObject(index) && !DBUtils.isInheritedObject(index);
    }

    protected boolean isIncludeDropInDDL(@NotNull OBJECT_TYPE table) {
        return true;
    }

    public static boolean isCompact(Map<String, Object> options) {
        return Boolean.TRUE.equals(options.get(DBPScriptObject.OPTION_SCRIPT_FORMAT_COMPACT));
    }

    public static String getDelimiter(Map<String, Object> options) {
        return isCompact(options) ? " " : GeneralUtils.getDefaultLineSeparator();
    }

    /**
     * Removes line comments from compact DDL without losing the rest of a multiline declaration.
     */
    @NotNull
    public static String removeLineComments(@NotNull String declaration, @NotNull SQLDialect dialect) {
        int comment = dialect.findLineCommentPos(declaration, 0);
        if (comment == -1) {
            return declaration;
        }
        StringBuilder result = new StringBuilder();
        int start = 0;
        while (comment != -1) {
            result.append(declaration, start, comment);
            int end = SQLUtils.getLineEnd(declaration, comment);
            if (end == declaration.length()) {
                return result.toString().stripTrailing();
            }
            // Keep tokens on either side of the comment separate.
            if (!result.isEmpty() && !Character.isWhitespace(result.charAt(result.length() - 1))) {
                result.append(' ');
            }
            start = end + (declaration.startsWith("\r\n", end) ? 2 : 1);
            comment = dialect.findLineCommentPos(declaration, start);
        }
        return result.append(declaration, start, declaration.length()).toString();
    }

    /**
     * Inserts a comma before the inline comment of the preceding declaration (if needed).
     *
     * @param query       the current SQL buffer
     * @param dialect     the dialect providing the comment marker and the quoting rules
     * @param startFrom   the position from which to start searching for a comment
     * @return updated index to be used for the next comment insertion pass
     */
    public static int appendCommaBeforeLastComment(@NotNull StringBuilder query, @NotNull SQLDialect dialect, int startFrom) {
        String declaration = query.substring(startFrom);
        int commentPos = dialect.findLineCommentPos(declaration, 0);
        // Keep the first comment of a trailing group. SQL after a comment (e.g. a CHECK closing
        // parenthesis) makes that comment part of the declaration instead.
        int trailingComment = commentPos;
        while (commentPos != -1) {
            int next = SQLUtils.getLineEnd(declaration, commentPos);
            while (next < declaration.length() && Character.isWhitespace(declaration.charAt(next))) {
                next++;
            }
            if (next == declaration.length()) {
                break;
            }
            commentPos = dialect.findLineCommentPos(declaration, next);
            if (commentPos != next) {
                trailingComment = commentPos;
            }
        }
        if (trailingComment != -1) {
            int insertPos = startFrom + trailingComment;
            while (insertPos > 0 && Character.isWhitespace(query.charAt(insertPos - 1))) {
                insertPos--;
            }

            boolean hasCommaBefore = insertPos > 0 && query.charAt(insertPos - 1) == ',';

            if (!hasCommaBefore) {
                query.insert(insertPos, ","); //$NON-NLS-1$
            }

            // Resume at the buffer end so that the next search never starts inside this comment
            return query.length();
        } else {
            query.append(","); //$NON-NLS-1$
            return query.length();
        }
    }
}

