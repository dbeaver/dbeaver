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
package org.jkiss.dbeaver.ext.mysql.ui.config;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.mysql.model.MySQLCatalog;
import org.jkiss.dbeaver.ext.mysql.model.MySQLGrant;
import org.jkiss.dbeaver.ext.mysql.model.MySQLPrivilege;
import org.jkiss.dbeaver.ext.mysql.model.MySQLProcedure;
import org.jkiss.dbeaver.ext.mysql.model.MySQLTableBase;
import org.jkiss.dbeaver.ext.mysql.model.MySQLTableColumn;
import org.jkiss.dbeaver.ext.mysql.model.MySQLUser;
import org.jkiss.dbeaver.ext.mysql.ui.internal.MySQLUIMessages;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.edit.DBECommand;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.impl.edit.DBECommandAbstract;
import org.jkiss.dbeaver.model.impl.edit.SQLDatabasePersistAction;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.utils.CommonUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;

/**
 * Grant/Revoke privilege command
 */
public class MySQLCommandGrantPrivilege extends DBECommandAbstract<MySQLUser> {

    private boolean grant;
    private boolean withGrantOption;
    private MySQLCatalog schema;
    private MySQLTableBase table;
    private MySQLProcedure procedure;
    private List<MySQLTableColumn> columns;
    // Stored spelling of a direct grant, including escaped schema wildcards.
    @Nullable
    private String schemaPattern;
    // Commands on the same object merge into one GRANT/REVOKE statement with several privileges
    private final List<MySQLPrivilege> privileges = new ArrayList<>();
    // A column REVOKE must name the column as the server stored it in the grant (it may differ in case
    // from the metadata name): stored spellings per privilege, absent - the metadata name
    private final Map<MySQLPrivilege, Map<MySQLTableColumn, String>> storedColumnNames = new HashMap<>();
    private final Map<MySQLPrivilege, Set<String>> retainedColumns = new LinkedHashMap<>();
    // Key in the merge user params: commands that must not merge with an earlier command (see merge())
    private static final Object MERGE_BLOCKED_KEY = new Object();

    public MySQLCommandGrantPrivilege(
        @NotNull MySQLUser user,
        boolean grant,
        boolean withGrantOption,
        @Nullable MySQLCatalog schema,
        @Nullable MySQLTableBase table,
        @NotNull MySQLPrivilege privilege
    ) {
        super(user, grant
            ? MySQLUIMessages.edit_command_grant_privilege_action_grant_privilege
            : MySQLUIMessages.edit_command_grant_privilege_name_revoke_privilege);
        this.grant = grant;
        this.withGrantOption = withGrantOption;
        this.schema = schema;
        this.table = table;
        addPrivilege(privilege);
    }

    /**
     * Grant/revoke a user-level (global or schema-wide) privilege with no specific table or procedure.
     */
    public MySQLCommandGrantPrivilege(
        @NotNull MySQLUser user,
        boolean grant,
        boolean withGrantOption,
        @Nullable MySQLCatalog schema,
        @NotNull MySQLPrivilege privilege
    ) {
        this(user, grant, withGrantOption, schema, (MySQLTableBase) null, privilege);
    }

    public MySQLCommandGrantPrivilege(
        @NotNull MySQLUser user,
        boolean grant,
        boolean withGrantOption,
        @Nullable MySQLCatalog schema,
        @Nullable MySQLProcedure procedure,
        @NotNull MySQLPrivilege privilege
    ) {
        super(user, grant
            ? MySQLUIMessages.edit_command_grant_privilege_action_grant_privilege
            : MySQLUIMessages.edit_command_grant_privilege_name_revoke_privilege);
        this.grant = grant;
        this.withGrantOption = withGrantOption;
        this.schema = schema;
        this.procedure = procedure;
        addPrivilege(privilege);
    }

    public MySQLCommandGrantPrivilege(
        @NotNull MySQLUser user,
        boolean grant,
        boolean withGrantOption,
        @Nullable MySQLCatalog schema,
        @Nullable MySQLTableBase table,
        @Nullable List<MySQLTableColumn> columns,
        @NotNull MySQLPrivilege privilege
    ) {
        super(user, grant
            ? MySQLUIMessages.edit_command_grant_privilege_action_grant_privilege
            : MySQLUIMessages.edit_command_grant_privilege_name_revoke_privilege);
        this.grant = grant;
        this.withGrantOption = withGrantOption;
        this.schema = schema;
        this.table = table;
        this.columns = columns;
        addPrivilege(privilege);
    }

    @Override
    public void updateModel() {
        getObject().clearGrantsCache();
    }

    @Nullable
    @Override
    public DBEPersistAction[] getPersistActions(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext executionContext,
        @NotNull Map<String, Object> options
    ) {
        StringJoiner privList = new StringJoiner(", "); //$NON-NLS-1$
        for (MySQLPrivilege privilege : privileges) {
            if (grant && privilege.isGrantOption()) {
                // Rendered as the WITH GRANT OPTION suffix in GRANT statements
                continue;
            }
            String privName = privilege.getFixedPrivilegeName().toUpperCase(Locale.ROOT);
            if (!CommonUtils.isEmpty(columns) && !privilege.isGrantOption()) {
                StringJoiner columnList = new StringJoiner(", ", " (", ")"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                for (MySQLTableColumn column : columns) {
                    columnList.add(DBUtils.getQuotedIdentifier(column.getDataSource(), getColumnName(privilege, column)));
                }
                privName += columnList.toString();
            }
            privList.add(privName);
        }
        String privString = privList.length() > 0 ? privList.toString()
            : "USAGE"; // grant option alone: GRANT USAGE ... WITH GRANT OPTION //$NON-NLS-1$
        String objectName = getObjectName();
        String account = getObject().getFullName();
        String grantTitle = MySQLUIMessages.edit_command_grant_privilege_action_grant_privilege;
        if (grant) {
            return new DBEPersistAction[] {new SQLDatabasePersistAction(grantTitle,
                "GRANT " + privString + " ON " + objectName + " TO " + account + (withGrantOption ? " WITH GRANT OPTION" : ""))};
        }
        DBEPersistAction revoke = new SQLDatabasePersistAction(
            MySQLUIMessages.edit_command_grant_privilege_name_revoke_privilege,
            "REVOKE " + privString + " ON " + objectName + " FROM " + account);
        if (retainedColumns.isEmpty()) {
            return new DBEPersistAction[] {revoke};
        }
        StringJoiner restore = new StringJoiner(", ");
        retainedColumns.forEach((privilege, names) -> restore.add(renderColumnPrivilege(getObject(), privilege, names)));
        return new DBEPersistAction[] {revoke, new SQLDatabasePersistAction(grantTitle,
            "GRANT " + restore + " ON " + objectName + " TO " + account)};
    }

    /** MySQL also removes the same column privilege on a table REVOKE. Snapshot the explicit grants at this step. */
    public void preserveColumnPrivileges(@NotNull Collection<MySQLGrant> grants, @NotNull MySQLPrivilege privilege) {
        if (grant || table == null || !CommonUtils.isEmpty(columns) || privilege.isGrantOption()) {
            return;
        }
        for (MySQLGrant row : grants) {
            if (row.matches(schema) && row.matches(table)) {
                Set<String> names = row.getColumnPrivileges().get(privilege);
                if (!CommonUtils.isEmpty(names)) {
                    retainedColumns.computeIfAbsent(privilege, p -> new LinkedHashSet<>()).addAll(names);
                }
            }
        }
    }

    @NotNull
    static String renderColumnPrivilege(
        @NotNull MySQLUser user,
        @NotNull MySQLPrivilege privilege,
        @NotNull Set<String> names
    ) {
        StringJoiner columns = new StringJoiner(", ", " (", ")");
        for (String name : names) {
            columns.add(DBUtils.getQuotedIdentifier(user.getDataSource(), name));
        }
        return privilege.getFixedPrivilegeName().toUpperCase(Locale.ROOT) + columns;
    }

    @Nullable
    @Override
    public DBECommand<?> merge(@Nullable DBECommand<?> prevCommand, @NotNull Map<Object, Object> userParams) {
        // Consolidation of pending commands happens in the Privileges page at toggle time
        // (see MySQLUserEditorPrivileges); here only exact duplicates are merged, and an opposite
        // command on the same privileges cancels out - the General page relies on that, it adds
        // a command per click. The merge must stay free of side effects on commands: the queue may be rebuilt many times.
        // The context offers each earlier command from the newest back. Once a newer one changes any of these
        // privileges on the same target (or revokes grants wholesale), an older duplicate or opposite must not
        // absorb this command: the statements' order decides the result (GRANT S; REVOKE S, I; GRANT S).
        Set<DBECommand<?>> blocked = getMergeBlocked(userParams);
        if (prevCommand instanceof MySQLCommandRevokeObjectGrants) {
            blocked.add(this);
        } else if (prevCommand instanceof MySQLCommandGrantPrivilege prevGrant
            && prevGrant.getObject() == getObject()
            && prevGrant.isSameObject(schema, schemaPattern, table, procedure)
        ) {
            if (!blocked.contains(this) && CommonUtils.equalObjects(prevGrant.columns, columns)
                && new HashSet<>(prevGrant.privileges).equals(new HashSet<>(privileges))
            ) {
                if (prevGrant.grant != grant) {
                    return null;
                }
                if (prevGrant.withGrantOption == withGrantOption) {
                    return prevCommand;
                }
            }
            // GRANT OPTION belongs to the whole object, even when different panels synthesize separate privileges.
            boolean sharedGrantOption = changesGrantOption() && prevGrant.changesGrantOption();
            boolean overlappingColumns = CommonUtils.isEmpty(columns) || CommonUtils.isEmpty(prevGrant.columns)
                || !Collections.disjoint(prevGrant.columns, columns);
            if (sharedGrantOption || (overlappingColumns && !Collections.disjoint(prevGrant.privileges, privileges))) {
                blocked.add(this);
            }
        }
        return super.merge(prevCommand, userParams);
    }

    private boolean changesGrantOption() {
        return withGrantOption || privileges.stream().anyMatch(MySQLPrivilege::isGrantOption);
    }

    @NotNull
    @SuppressWarnings("unchecked")
    private static Set<DBECommand<?>> getMergeBlocked(@NotNull Map<Object, Object> userParams) {
        if (!(userParams.get(MERGE_BLOCKED_KEY) instanceof Set<?>)) {
            userParams.put(MERGE_BLOCKED_KEY, Collections.newSetFromMap(new IdentityHashMap<>()));
        }
        return (Set<DBECommand<?>>) userParams.get(MERGE_BLOCKED_KEY);
    }

    public boolean isGrant() {
        return grant;
    }

    public boolean isWithGrantOption() {
        return withGrantOption;
    }

    public boolean hasSameTarget(
        @Nullable MySQLCatalog schema,
        @Nullable String schemaPattern,
        @Nullable MySQLTableBase table,
        @Nullable MySQLProcedure procedure,
        @Nullable List<MySQLTableColumn> columns
    ) {
        return isSameObject(schema, schemaPattern, table, procedure) && CommonUtils.equalObjects(this.columns, columns);
    }

    private boolean isSameObject(
        @Nullable MySQLCatalog schema,
        @Nullable String schemaPattern,
        @Nullable MySQLTableBase table,
        @Nullable MySQLProcedure procedure
    ) {
        return this.schema == schema && CommonUtils.equalObjects(this.schemaPattern, schemaPattern)
            && this.table == table && this.procedure == procedure;
    }

    public void setSchemaPattern(@Nullable String schemaPattern) {
        this.schemaPattern = schemaPattern;
    }

    @Nullable
    public String getSchemaPattern() {
        return schemaPattern;
    }

    /**
     * Adds a privilege to this statement. For a GRANT the grant-option pseudo-privilege also turns
     * on the {@code WITH GRANT OPTION} suffix, so both always change together.
     */
    public void addPrivilege(@NotNull MySQLPrivilege privilege) {
        if (!privileges.contains(privilege)) {
            privileges.add(privilege);
        }
        if (grant && privilege.isGrantOption()) {
            withGrantOption = true;
        }
    }

    /**
     * Removes a privilege from this statement. For a GRANT removing the grant-option
     * pseudo-privilege also drops the {@code WITH GRANT OPTION} suffix.
     */
    public boolean removePrivilege(@NotNull MySQLPrivilege privilege) {
        boolean removed = privileges.remove(privilege);
        storedColumnNames.remove(privilege);
        retainedColumns.remove(privilege);
        if (grant && privilege.isGrantOption() && withGrantOption) {
            withGrantOption = false;
            removed = true;
        }
        return removed;
    }

    /**
     * Sets the column names a column REVOKE of the privilege uses: the spelling stored in the grant row.
     */
    public void setStoredColumnNames(@NotNull MySQLPrivilege privilege, @NotNull Map<MySQLTableColumn, String> names) {
        if (!names.isEmpty()) {
            storedColumnNames.computeIfAbsent(privilege, p -> new HashMap<>()).putAll(names);
        }
    }

    /**
     * The column name this statement uses for the privilege: the stored spelling of a revoked column
     * privilege, otherwise the metadata name.
     */
    @NotNull
    public String getColumnName(@NotNull MySQLPrivilege privilege, @NotNull MySQLTableColumn column) {
        String stored = storedColumnNames.getOrDefault(privilege, Collections.emptyMap()).get(column);
        return stored != null ? stored : column.getName();
    }

    @NotNull
    public List<MySQLPrivilege> getPrivileges() {
        return List.copyOf(privileges);
    }

    @Nullable
    public MySQLCatalog getSchema() {
        return schema;
    }

    @Nullable
    public MySQLTableBase getTable() {
        return table;
    }

    @Nullable
    public MySQLProcedure getProcedure() {
        return procedure;
    }

    @Nullable
    public List<MySQLTableColumn> getColumns() {
        return columns;
    }

    public boolean isEmptyCommand() {
        return privileges.isEmpty() && !withGrantOption;
    }

    private @NotNull String getObjectName() {
        if (procedure != null) {
            return procedure.getProcedureType().name() + " " + //$NON-NLS-1$
                (schema == null ? "*" : DBUtils.getQuotedIdentifier(schema)) + "." + //$NON-NLS-1$ //$NON-NLS-2$
                DBUtils.getQuotedIdentifier(procedure);
        }
        String storedSchema = schemaPattern;
        if (storedSchema == null && schema != null && table == null) {
            String exactName = MySQLGrant.getSchemaGrantName(schema);
            if (!exactName.equals(schema.getName())) {
                storedSchema = exactName;
            }
        }
        if (storedSchema != null) {
            return "`" + storedSchema.replace("`", "``") + "`." + //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
                (table == null ? "*" : DBUtils.getQuotedIdentifier(table)); //$NON-NLS-1$
        }
        return
            (schema == null ? "*" : DBUtils.getQuotedIdentifier(schema)) + "." + //$NON-NLS-1$ //$NON-NLS-2$
            (table == null ? "*" : DBUtils.getQuotedIdentifier(table)); //$NON-NLS-1$
    }

}
