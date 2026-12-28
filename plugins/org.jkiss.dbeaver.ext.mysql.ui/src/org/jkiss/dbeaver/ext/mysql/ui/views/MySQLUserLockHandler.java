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
package org.jkiss.dbeaver.ext.mysql.ui.views;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.runtime.IConfigurationElement;
import org.eclipse.core.runtime.IExecutableExtension;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.jface.viewers.ISelectionProvider;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.osgi.util.NLS;
import org.eclipse.ui.commands.IElementUpdater;
import org.eclipse.ui.handlers.HandlerUtil;
import org.eclipse.ui.menus.UIElement;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.mysql.model.MySQLDataSource;
import org.jkiss.dbeaver.ext.mysql.model.MySQLUser;
import org.jkiss.dbeaver.ext.mysql.ui.internal.MySQLUIMessages;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.DBCStatement;
import org.jkiss.dbeaver.model.exec.DBCStatementType;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseNode;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.ActionUtils;
import org.jkiss.dbeaver.ui.UIUtils;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Locks or unlocks the user accounts selected in the navigator (ALTER USER ... ACCOUNT LOCK/UNLOCK)
 */
public class MySQLUserLockHandler extends AbstractHandler implements IElementUpdater, IExecutableExtension {

    public static final String CMD_LOCK = "org.jkiss.dbeaver.ext.mysql.user.lock"; //$NON-NLS-1$
    public static final String CMD_UNLOCK = "org.jkiss.dbeaver.ext.mysql.user.unlock"; //$NON-NLS-1$

    private String commandId = CMD_LOCK;

    @Override
    public void setInitializationData(@NotNull IConfigurationElement config, @Nullable String propertyName, @Nullable Object data) {
        // One handler instance is registered per command
        commandId = config.getAttribute("commandId"); //$NON-NLS-1$
    }

    @Override
    public void updateElement(@NotNull UIElement element, @Nullable Map parameters) {
        String commandName = ActionUtils.findCommandName(commandId);
        element.setText(commandName);
        ISelectionProvider selectionProvider = UIUtils.getSelectionProvider(element.getServiceLocator());
        if (selectionProvider != null
            && selectionProvider.getSelection() instanceof IStructuredSelection selection
            && selection.size() > 1
        ) {
            // Like "Delete User (2)": the count is the number of accounts the command will change
            int count = getAffectedUsers(selection, CMD_LOCK.equals(commandId)).size();
            element.setText(NLS.bind(MySQLUIMessages.user_lock_command_with_count, commandName, count));
        }
    }

    @Nullable
    @Override
    public Object execute(@NotNull ExecutionEvent event) {
        boolean lock = CMD_LOCK.equals(event.getCommand().getId());
        List<MySQLUser> users = getAffectedUsers(HandlerUtil.getCurrentSelection(event), lock);
        if (users.isEmpty()) {
            return null;
        }
        String script = users.stream()
            .map(user -> user.getAccountLockStatement(lock) + ";")
            .collect(Collectors.joining("\n"));
        boolean confirmed = UIUtils.confirmAction(
            HandlerUtil.getActiveShell(event),
            lock ? MySQLUIMessages.user_lock_confirm_title : MySQLUIMessages.user_unlock_confirm_title,
            NLS.bind(lock ? MySQLUIMessages.user_lock_confirm_message : MySQLUIMessages.user_unlock_confirm_message, users.size(), script)
        );
        if (!confirmed) {
            return null;
        }
        try {
            UIUtils.runInProgressService(monitor -> {
                try {
                    changeLockState(monitor, users, lock);
                } catch (DBException e) {
                    throw new InvocationTargetException(e);
                }
            });
        } catch (InvocationTargetException e) {
            DBWorkbench.getPlatformUI().showError(MySQLUIMessages.user_lock_error_title, null, e.getTargetException());
        } catch (InterruptedException e) {
            // Cancelled by user
        }
        return null;
    }

    /**
     * Selected accounts that the command changes: in a mixed selection, locking skips the already locked ones
     * and unlocking skips the unlocked ones.
     */
    @NotNull
    private static List<MySQLUser> getAffectedUsers(@Nullable ISelection selection, boolean lock) {
        List<MySQLUser> users = new ArrayList<>();
        if (selection instanceof IStructuredSelection structuredSelection) {
            for (Object element : structuredSelection) {
                MySQLUser user = null;
                if (element instanceof DBNDatabaseNode node && node.getObject() instanceof MySQLUser nodeUser) {
                    user = nodeUser;
                } else if (element instanceof MySQLUser selectedUser) {
                    user = selectedUser;
                }
                if (user != null && user.canChangeLockState(lock)) {
                    users.add(user);
                }
            }
        }
        return users;
    }

    private static void changeLockState(
        @NotNull DBRProgressMonitor monitor,
        @NotNull List<MySQLUser> users,
        boolean lock
    ) throws DBException {
        Map<MySQLDataSource, List<MySQLUser>> bySource = users.stream()
            .collect(Collectors.groupingBy(MySQLUser::getDataSource, LinkedHashMap::new, Collectors.toList()));
        monitor.beginTask(lock ? MySQLUIMessages.user_lock_confirm_title : MySQLUIMessages.user_unlock_confirm_title, users.size());
        try {
            for (var entry : bySource.entrySet()) {
                if (monitor.isCanceled()) {
                    break;
                }
                MySQLDataSource source = entry.getKey();
                // ALTER USER implicitly commits, so never run it on a connection shared with an editor.
                String task = "Change account locks";
                try (DBCExecutionContext context = source.getDefaultInstance().openIsolatedContext(monitor, task, null);
                     DBCSession session = context.openSession(monitor, DBCExecutionPurpose.UTIL, task)) {
                    changeLockState(monitor, session, entry.getValue(), lock);
                }
            }
        } finally {
            monitor.done();
        }
    }

    private static void changeLockState(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCSession session,
        @NotNull List<MySQLUser> users,
        boolean lock
    ) throws DBException {
        for (MySQLUser user : users) {
            if (monitor.isCanceled()) {
                break;
            }
            if (user.canChangeLockState(lock)) {
                monitor.subTask(user.getName());
                try (DBCStatement statement = session.prepareStatement(
                    DBCStatementType.SCRIPT, user.getAccountLockStatement(lock), false, false, false
                )) {
                    statement.executeStatement();
                }
                user.refreshLockState(monitor, lock);
                DBUtils.fireObjectUpdate(user);
            }
            monitor.worked(1);
        }
    }
}
