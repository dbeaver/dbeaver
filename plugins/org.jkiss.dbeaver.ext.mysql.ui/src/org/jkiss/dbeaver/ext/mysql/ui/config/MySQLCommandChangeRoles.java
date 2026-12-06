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
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.mysql.model.MySQLRole;
import org.jkiss.dbeaver.ext.mysql.model.MySQLRoleGrant;
import org.jkiss.dbeaver.ext.mysql.model.MySQLUser;
import org.jkiss.dbeaver.ext.mysql.ui.internal.MySQLUIMessages;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.impl.edit.DBECommandAbstract;
import org.jkiss.dbeaver.model.impl.edit.SQLDatabasePersistAction;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Changes the roles granted to a user or a role, and its default roles
 */
public class MySQLCommandChangeRoles extends DBECommandAbstract<MySQLUser> {

    @NotNull
    private final List<MySQLRoleGrant> oldGrants;
    @NotNull
    private List<MySQLRoleGrant> newGrants;

    public MySQLCommandChangeRoles(
        @NotNull MySQLUser user,
        @NotNull List<MySQLRoleGrant> oldGrants,
        @NotNull List<MySQLRoleGrant> newGrants
    ) {
        super(user, MySQLUIMessages.edit_command_change_roles_name);
        this.oldGrants = List.copyOf(oldGrants);
        this.newGrants = List.copyOf(newGrants);
    }

    @NotNull
    public List<MySQLRoleGrant> getOldGrants() {
        return oldGrants;
    }

    @NotNull
    public List<MySQLRoleGrant> getNewGrants() {
        return newGrants;
    }

    public void setNewGrants(@NotNull List<MySQLRoleGrant> newGrants) {
        this.newGrants = List.copyOf(newGrants);
    }

    @Override
    public void validateCommand(@NotNull DBRProgressMonitor monitor, @NotNull Map<String, Object> options) throws DBException {
        if (getObject().getDataSource().isMariaDB() && newGrants.stream().filter(MySQLRoleGrant::isDefaultRole).count() > 1) {
            throw new DBException("MariaDB supports only one default role");
        }
        super.validateCommand(monitor, options);
    }

    @NotNull
    @Override
    public DBEPersistAction[] getPersistActions(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext executionContext,
        @NotNull Map<String, Object> options
    ) {
        List<DBEPersistAction> actions = new ArrayList<>();
        for (String statement : MySQLRole.getChangeRoleGrantsStatements(
            getObject(), oldGrants, newGrants, getObject().getDataSource().isMariaDB())) {
            actions.add(new SQLDatabasePersistAction(getTitle(), statement) {
                @Override
                public void afterExecute(@NotNull DBCSession session, @Nullable Throwable error) {
                    getObject().clearRoleGrantsCache();
                    // The changed roles list this account among their members
                    for (MySQLRoleGrant grant : oldGrants) {
                        grant.getRole().clearMembersCache();
                    }
                    for (MySQLRoleGrant grant : newGrants) {
                        grant.getRole().clearMembersCache();
                    }
                }
            });
        }
        return actions.toArray(new DBEPersistAction[0]);
    }
}
