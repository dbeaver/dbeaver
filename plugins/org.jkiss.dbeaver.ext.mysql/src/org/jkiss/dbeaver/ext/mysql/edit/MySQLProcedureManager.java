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
package org.jkiss.dbeaver.ext.mysql.edit;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBDatabaseException;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.mysql.MySQLMessages;
import org.jkiss.dbeaver.ext.mysql.MySQLUtils;
import org.jkiss.dbeaver.ext.mysql.model.MySQLCatalog;
import org.jkiss.dbeaver.ext.mysql.model.MySQLDataSource;
import org.jkiss.dbeaver.ext.mysql.model.MySQLProcedure;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.edit.DBECommandContext;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.edit.SQLDatabasePersistAction;
import org.jkiss.dbeaver.model.impl.sql.edit.SQLObjectEditor;
import org.jkiss.dbeaver.model.lsm.sql.dialect.MariaDBRoutineHeader;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.struct.cache.DBSObjectCache;
import org.jkiss.utils.CommonUtils;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;

/**
 * MySQLProcedureManager
 */
public class MySQLProcedureManager extends SQLObjectEditor<MySQLProcedure, MySQLCatalog> {

    @Nullable
    @Override
    public DBSObjectCache<MySQLCatalog, MySQLProcedure> getObjectsCache(MySQLProcedure object)
    {
        return object.getContainer().getProceduresCache();
    }

    @Override
    public long getMakerOptions(@NotNull DBPDataSource dataSource)
    {
        return FEATURE_EDITOR_ON_CREATE;
    }

    @Override
    protected void validateObjectProperties(
        @NotNull DBRProgressMonitor monitor,
        @NotNull ObjectChangeCommand command,
        @NotNull Map<String, Object> options
    ) throws DBException {
        if (CommonUtils.isEmpty(command.getObject().getName())) {
            throw new DBException("Procedure name cannot be empty");
        }
        if (CommonUtils.isEmpty(command.getObject().getDeclaration())) {
            throw new DBException("Procedure body cannot be empty");
        }
    }

    @Override
    protected MySQLProcedure createDatabaseObject(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBECommandContext context,
        @NotNull Object container,
        @Nullable Object copyFrom,
        @NotNull Map<String, Object> options
    ) {
        return new MySQLProcedure((MySQLCatalog) container);
    }

    @Override
    protected void addObjectCreateActions(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext executionContext,
        @NotNull List<DBEPersistAction> actions,
        @NotNull ObjectCreateCommand command,
        @NotNull Map<String, Object> options
    ) throws DBException {
        MySQLProcedure routine = command.getObject();
        String declaration = routine.getDeclaration();
        if (supportsRoutineReplacement(routine.getDataSource())
            && getRoutineHeader(monitor, executionContext, declaration).orReplace()) {
            throw new DBException("Cannot use CREATE OR REPLACE when creating a new routine");
        }
        actions.add(new SQLDatabasePersistAction("Create procedure", declaration, true));
    }

    @Override
    protected void addObjectModifyActions(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext executionContext,
        @NotNull List<DBEPersistAction> actions,
        @NotNull ObjectChangeCommand command,
        @NotNull Map<String, Object> options
    ) throws DBException {
        MySQLProcedure routine = command.getObject();
        if (supportsRoutineReplacement(routine.getDataSource())) {
            actions.add(new SQLDatabasePersistAction(
                MySQLMessages.task_replace_routine, getReplacementDeclaration(monitor, executionContext, routine), true
            ));
        } else {
            actions.add(new SQLDatabasePersistAction(
                "Drop procedure",
                "DROP " + routine.getProcedureType() + " IF EXISTS " + routine.getFullyQualifiedName(DBPEvaluationContext.DDL)
            ));
            actions.add(new SQLDatabasePersistAction("Create procedure", routine.getDeclaration(), true));
        }
    }

    @Override
    protected void addObjectDeleteActions(@NotNull DBRProgressMonitor monitor, @NotNull DBCExecutionContext executionContext, @NotNull List<DBEPersistAction> actions, @NotNull ObjectDeleteCommand command, @NotNull Map<String, Object> options)
    {
        actions.add(
            new SQLDatabasePersistAction("Drop procedure", "DROP " + command.getObject().getProcedureType() + " " + command.getObject().getFullyQualifiedName(DBPEvaluationContext.DDL)) //$NON-NLS-2$
        );
    }

    private static boolean supportsRoutineReplacement(@NotNull MySQLDataSource dataSource) {
        return dataSource.isMariaDB() && dataSource.isServerVersionAtLeast(10, 1);
    }

    @NotNull
    private static MariaDBRoutineHeader getRoutineHeader(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext executionContext,
        @Nullable String declaration
    ) throws DBException {
        if (declaration != null) {
            MariaDBRoutineHeader header = MariaDBRoutineHeader.parse(declaration, null);
            if (header == null && (declaration.indexOf('\\') >= 0 || declaration.indexOf('"') >= 0)) {
                header = MariaDBRoutineHeader.parse(declaration, readSessionSqlMode(monitor, executionContext));
            }
            if (header != null) {
                return header;
            }
        }
        throw new DBException("Expected a CREATE PROCEDURE or CREATE FUNCTION declaration");
    }

    @NotNull
    private static String readSessionSqlMode(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext executionContext
    ) throws DBException {
        try (DBCSession session = executionContext.openSession(
            monitor, DBCExecutionPurpose.META, MySQLMessages.task_read_session_sql_mode
        )) {
            String sqlMode = MySQLUtils.readSessionSqlMode((JDBCSession) session);
            if (sqlMode == null) {
                throw new DBException("Could not read the session SQL mode");
            }
            return sqlMode;
        } catch (SQLException e) {
            throw new DBDatabaseException(e, executionContext.getDataSource());
        }
    }

    @NotNull
    private static String getReplacementDeclaration(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext executionContext,
        @NotNull MySQLProcedure routine
    ) throws DBException {
        String declaration = routine.getDeclaration();
        MariaDBRoutineHeader header = getRoutineHeader(monitor, executionContext, declaration);
        SQLDialect dialect = routine.getDataSource().getSQLDialect();
        MariaDBRoutineHeader.Name catalog = header.catalog();
        String declaredCatalog = catalog == null ? null : dialect.getUnquotedIdentifier(catalog.text(), true);
        String catalogName = routine.getContainer().getName();
        MariaDBRoutineHeader.Name name = header.name();
        String declaredName = dialect.getUnquotedIdentifier(name.text(), true);
        String routineName = routine.getName();
        // The source is editable. Never inject OR REPLACE for a different object, or rely on the session's default catalog.
        if (!routine.getProcedureType().name().equalsIgnoreCase(header.kind())
            || !routineName.equalsIgnoreCase(declaredName)
            || (declaredCatalog != null && !catalogName.equals(declaredCatalog)
                && !(dialect.useCaseInsensitiveNameLookup() && catalogName.equalsIgnoreCase(declaredCatalog)))) {
            throw new DBException("The routine declaration must target the routine being edited");
        }
        if (header.ifNotExists()) {
            throw new DBException("Cannot use IF NOT EXISTS when replacing a routine");
        }

        StringBuilder replacement = new StringBuilder(declaration);
        // Use the metadata spelling for case-only matches rather than rely on Java and MariaDB folding names identically.
        if (!routineName.equals(declaredName)) {
            replacement.replace(name.start(), name.end(), MySQLUtils.quoteBacktickIdentifier(routineName));
        }
        if (catalog == null) {
            replacement.insert(name.start(), MySQLUtils.quoteBacktickIdentifier(catalogName) + ".");
        } else if (!catalogName.equals(declaredCatalog)) {
            replacement.replace(catalog.start(), catalog.end(), MySQLUtils.quoteBacktickIdentifier(catalogName));
        }
        if (!header.orReplace()) {
            replacement.insert(header.createEnd(), " OR REPLACE");
        }
        return replacement.toString();
    }
}

