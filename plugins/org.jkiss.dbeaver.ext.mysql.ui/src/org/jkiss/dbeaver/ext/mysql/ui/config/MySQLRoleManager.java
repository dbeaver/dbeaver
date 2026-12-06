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
import org.jkiss.dbeaver.ext.mysql.model.MySQLDataSource;
import org.jkiss.dbeaver.ext.mysql.model.MySQLRole;
import org.jkiss.dbeaver.ext.mysql.ui.internal.MySQLUIMessages;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.edit.DBECommandContext;
import org.jkiss.dbeaver.model.edit.DBEObjectMaker;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.impl.edit.AbstractObjectManager;
import org.jkiss.dbeaver.model.impl.edit.DBECommandAbstract;
import org.jkiss.dbeaver.model.impl.edit.SQLDatabasePersistAction;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.cache.DBSObjectCache;
import org.jkiss.dbeaver.ui.UITask;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.dialogs.EnterNameDialog;
import org.jkiss.utils.CommonUtils;

import java.util.Map;

/**
 * Creates (CREATE ROLE) and drops (DROP ROLE) roles. Granted roles are edited on the Roles page of the user editor.
 */
public class MySQLRoleManager extends AbstractObjectManager<MySQLRole> implements DBEObjectMaker<MySQLRole, MySQLDataSource> {

    // A MySQL role is created for any host by default
    private static final String ANY_HOST = "%"; //$NON-NLS-1$

    @Override
    public long getMakerOptions(@NotNull DBPDataSource dataSource) {
        return FEATURE_SAVE_IMMEDIATELY;
    }

    @Nullable
    @Override
    public DBSObjectCache<? extends DBSObject, MySQLRole> getObjectsCache(MySQLRole object) {
        return null;
    }

    @Override
    public boolean canCreateObject(@NotNull Object container) {
        // Roles are created in the Roles folder of the connection, not in the granted roles of an account
        return container instanceof MySQLDataSource dataSource && dataSource.supportsRoles();
    }

    @Override
    public boolean canDeleteObject(@NotNull MySQLRole object) {
        return true;
    }

    @Nullable
    @Override
    public MySQLRole createNewObject(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBECommandContext commandContext,
        @NotNull Object container,
        @Nullable Object copyFrom,
        @NotNull Map<String, Object> options
    ) {
        MySQLDataSource dataSource = (MySQLDataSource) container;
        String roleName = UITask.run(() -> EnterNameDialog.chooseName(
            UIUtils.getActiveWorkbenchShell(), MySQLUIMessages.edit_role_manager_dialog_role_name, ""));
        if (CommonUtils.isEmpty(roleName)) {
            return null;
        }
        MySQLRole role = new MySQLRole(dataSource, null);
        role.setUserName(roleName.trim());
        // MariaDB roles have no host
        role.setHost(dataSource.isMariaDB() ? "" : ANY_HOST);
        commandContext.addCommand(new CommandCreateRole(role), new CreateObjectReflector<>(this), true);
        return role;
    }

    @Override
    public void deleteObject(@NotNull DBECommandContext commandContext, @NotNull MySQLRole role, @NotNull Map<String, Object> options) {
        commandContext.addCommand(new CommandDropRole(role), new DeleteObjectReflector<>(this), true);
    }

    private static class CommandCreateRole extends DBECommandAbstract<MySQLRole> {
        CommandCreateRole(@NotNull MySQLRole role) {
            super(role, MySQLUIMessages.edit_role_manager_command_create_role);
        }

        @Override
        public void validateCommand(@NotNull DBRProgressMonitor monitor, @NotNull Map<String, Object> options) throws DBException {
            MySQLRole role = getObject();
            if (role.getDataSource().getAccounts(monitor).stream()
                .anyMatch(account -> account != role && account.getUserName().equals(role.getUserName()) && account.getHost().equals(role.getHost()))) {
                throw new DBException("Cannot create role: account '%s' already exists".formatted(role.getName()));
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
            return new DBEPersistAction[] {
                new SQLDatabasePersistAction(getTitle(), "CREATE ROLE " + getObject().getFullName()) { //$NON-NLS-1$
                    @Override
                    public void afterExecute(@NotNull DBCSession session, @Nullable Throwable error) {
                        if (error == null) {
                            getObject().setPersisted(true);
                            getObject().getDataSource().resetUsers();
                        }
                    }
                }
            };
        }
    }

    private static class CommandDropRole extends DBECommandAbstract<MySQLRole> {
        CommandDropRole(@NotNull MySQLRole role) {
            super(role, MySQLUIMessages.edit_role_manager_command_drop_role);
        }

        @NotNull
        @Override
        public DBEPersistAction[] getPersistActions(
            @NotNull DBRProgressMonitor monitor,
            @NotNull DBCExecutionContext executionContext,
            @NotNull Map<String, Object> options
        ) {
            return new DBEPersistAction[] {
                new SQLDatabasePersistAction(getTitle(), "DROP ROLE " + getObject().getFullName()) { //$NON-NLS-1$
                    @Override
                    public void afterExecute(@NotNull DBCSession session, @Nullable Throwable error) {
                        if (error == null) {
                            getObject().setPersisted(false);
                            // Roles granted to other accounts are gone with the role
                            getObject().getDataSource().resetUsers();
                        }
                    }
                }
            };
        }
    }
}
