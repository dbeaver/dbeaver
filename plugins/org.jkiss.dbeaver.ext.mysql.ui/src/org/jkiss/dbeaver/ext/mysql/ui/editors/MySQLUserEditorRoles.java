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
package org.jkiss.dbeaver.ext.mysql.ui.editors;

import org.eclipse.jface.viewers.*;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Table;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.mysql.model.MySQLGrant;
import org.jkiss.dbeaver.ext.mysql.model.MySQLRole;
import org.jkiss.dbeaver.ext.mysql.model.MySQLRoleGrant;
import org.jkiss.dbeaver.ext.mysql.model.MySQLUser;
import org.jkiss.dbeaver.ext.mysql.ui.config.MySQLCommandChangeRoles;
import org.jkiss.dbeaver.ext.mysql.ui.internal.MySQLUIMessages;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.edit.DBECommandContext;
import org.jkiss.dbeaver.model.edit.DBECommandReflector;
import org.jkiss.dbeaver.model.impl.edit.DBECommandAdapter;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.load.DatabaseLoadService;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.BaseThemeSettings;
import org.jkiss.dbeaver.ui.LoadingJob;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.CustomCheckboxCellEditor;
import org.jkiss.dbeaver.ui.controls.ListContentProvider;
import org.jkiss.dbeaver.ui.controls.ViewerColumnController;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Roles granted to a user or to a role: granted, with admin option, default (activated on connect).
 * MySQL accepts several default roles, MariaDB only one.
 */
public class MySQLUserEditorRoles extends MySQLUserEditorAbstract {

    private static final String CHECKED_TEXT = "[v]"; //$NON-NLS-1$
    private static final String UNCHECKED_TEXT = "[  ]"; //$NON-NLS-1$

    private PageControl pageControl;
    private TableViewer rolesViewer;
    private ViewerColumnController<Object, Object> columnsController;
    private boolean isLoaded;
    private final List<RoleRow> rows = new ArrayList<>();
    // Granted roles as they are on the server (since the last load or save)
    private List<MySQLRoleGrant> savedGrants = List.of();
    // The pending change of this page; null if there is none
    @Nullable
    private MySQLCommandChangeRoles changeCommand;
    private final RolesReflector reflector = new RolesReflector();
    private CommandListener commandListener;

    private static class RoleRow {
        final MySQLRole role;
        boolean granted;
        boolean adminOption;
        boolean defaultRole;

        RoleRow(@NotNull MySQLRole role) {
            this.role = role;
        }
    }

    private enum RoleFlag {
        GRANTED, ADMIN_OPTION, DEFAULT_ROLE
    }

    @Override
    public void createPartControl(@NotNull Composite parent) {
        pageControl = new PageControl(parent);

        Composite container = UIUtils.createPlaceholder(pageControl, 1, 5);
        container.setLayoutData(new GridData(GridData.FILL_BOTH));

        rolesViewer = new TableViewer(container, SWT.BORDER | SWT.V_SCROLL | SWT.H_SCROLL | SWT.FULL_SELECTION);
        Table table = rolesViewer.getTable();
        table.setHeaderVisible(true);
        table.setLinesVisible(true);
        table.setLayoutData(new GridData(GridData.FILL_BOTH));

        columnsController = new ViewerColumnController<>("MySQLUserRolesEditor", rolesViewer); //$NON-NLS-1$
        columnsController.addColumn(
            MySQLUIMessages.editors_user_editor_roles_column_role,
            MySQLUIMessages.editors_user_editor_roles_column_role,
            SWT.LEFT, true, true, new CellLabelProvider() {
                @Override
                public void update(@NotNull ViewerCell cell) {
                    RoleRow row = (RoleRow) cell.getElement();
                    cell.setText(row.role.getName());
                    cell.setFont(row.granted ? BaseThemeSettings.instance.treeAndTableFontBold : null);
                }
            });
        addFlagColumn(columnsController, RoleFlag.GRANTED,
            MySQLUIMessages.editors_user_editor_roles_column_granted,
            MySQLUIMessages.editors_user_editor_roles_column_granted_tip);
        addFlagColumn(columnsController, RoleFlag.ADMIN_OPTION,
            MySQLUIMessages.editors_user_editor_roles_column_admin,
            MySQLUIMessages.editors_user_editor_roles_column_admin_tip);
        addFlagColumn(columnsController, RoleFlag.DEFAULT_ROLE,
            MySQLUIMessages.editors_user_editor_roles_column_default,
            getDatabaseObject().getDataSource().isMariaDB()
                ? MySQLUIMessages.editors_user_editor_roles_column_default_tip_mariadb
                : MySQLUIMessages.editors_user_editor_roles_column_default_tip);
        columnsController.createColumns(false);
        rolesViewer.setContentProvider(new ListContentProvider());
        // Double-click on a role name opens the role (clicks on the flag columns toggle the flags)
        table.addListener(SWT.MouseDoubleClick, event -> {
            ViewerCell cell = rolesViewer.getCell(new Point(event.x, event.y));
            if (cell != null && cell.getColumnIndex() == 0 && cell.getElement() instanceof RoleRow row) {
                DBWorkbench.getPlatformUI().openEntityEditor(row.role);
            }
        });

        pageControl.createProgressPanel();

        commandListener = new CommandListener();
        DBECommandContext context = getEditorInput().getCommandContext();
        if (context != null) {
            context.addCommandListener(commandListener);
        }
    }

    private void addFlagColumn(
        @NotNull ViewerColumnController<Object, Object> columnsController,
        @NotNull RoleFlag flag,
        @NotNull String name,
        @NotNull String description
    ) {
        columnsController.addColumn(
            name, description, SWT.CENTER, true, true, false, null,
            new CellLabelProvider() {
                @Override
                public void update(@NotNull ViewerCell cell) {
                    cell.setText(getFlag((RoleRow) cell.getElement(), flag) ? CHECKED_TEXT : UNCHECKED_TEXT);
                }
            },
            new EditingSupport(rolesViewer) {
                @NotNull
                @Override
                protected CellEditor getCellEditor(@NotNull Object element) {
                    return new CustomCheckboxCellEditor(rolesViewer.getTable(), true);
                }

                @Override
                protected boolean canEdit(@NotNull Object element) {
                    return getDatabaseObject().isPersisted();
                }

                @NotNull
                @Override
                protected Object getValue(@NotNull Object element) {
                    return getFlag((RoleRow) element, flag);
                }

                @Override
                protected void setValue(@NotNull Object element, @Nullable Object value) {
                    RoleRow row = (RoleRow) element;
                    boolean checked = Boolean.TRUE.equals(value);
                    if (getFlag(row, flag) != checked) {
                        setFlag(row, flag, checked);
                        rolesViewer.refresh();
                        updateChangeCommand();
                    }
                }
            });
    }

    private static boolean getFlag(@NotNull RoleRow row, @NotNull RoleFlag flag) {
        return switch (flag) {
            case GRANTED -> row.granted;
            case ADMIN_OPTION -> row.adminOption;
            case DEFAULT_ROLE -> row.defaultRole;
        };
    }

    /**
     * Admin option and default need the role to be granted; revoking the role clears them
     */
    private void setFlag(@NotNull RoleRow row, @NotNull RoleFlag flag, boolean checked) {
        switch (flag) {
            case GRANTED -> {
                row.granted = checked;
                if (!checked) {
                    row.adminOption = false;
                    row.defaultRole = false;
                }
            }
            case ADMIN_OPTION -> {
                row.adminOption = checked;
                row.granted |= checked;
            }
            case DEFAULT_ROLE -> {
                if (checked && getDatabaseObject().getDataSource().isMariaDB()) {
                    // MariaDB has one default role
                    for (RoleRow other : rows) {
                        other.defaultRole = false;
                    }
                }
                row.defaultRole = checked;
                row.granted |= checked;
            }
        }
    }

    @NotNull
    private List<MySQLRoleGrant> getRowGrants() {
        List<MySQLRoleGrant> grants = new ArrayList<>();
        for (RoleRow row : rows) {
            if (row.granted) {
                grants.add(new MySQLRoleGrant(row.role, row.adminOption, row.defaultRole));
            }
        }
        return grants;
    }

    private void showGrants(@NotNull List<MySQLRoleGrant> grants) {
        Map<MySQLRole, MySQLRoleGrant> grantByRole = new HashMap<>();
        for (MySQLRoleGrant grant : grants) {
            grantByRole.put(grant.getRole(), grant);
        }
        for (RoleRow row : rows) {
            MySQLRoleGrant grant = grantByRole.get(row.role);
            row.granted = grant != null;
            row.adminOption = grant != null && grant.isAdminOption();
            row.defaultRole = grant != null && grant.isDefaultRole();
        }
        if (!rolesViewer.getControl().isDisposed()) {
            rolesViewer.refresh();
        }
    }

    private void updateChangeCommand() {
        List<MySQLRoleGrant> grants = getRowGrants();
        if (changeCommand == null) {
            changeCommand = new MySQLCommandChangeRoles(getDatabaseObject(), savedGrants, grants);
            addChangeCommand(changeCommand, reflector);
        } else {
            changeCommand.setNewGrants(grants);
            updateChangeCommand(changeCommand, reflector);
        }
    }

    @Override
    public void activatePart() {
        if (isLoaded) {
            return;
        }
        isLoaded = true;
        MySQLUser user = getDatabaseObject();
        LoadingJob.createService(
            new DatabaseLoadService<List<MySQLRoleGrant>>(MySQLUIMessages.editors_user_editor_roles_load_roles, user.getDataSource()) {
                @Override
                public List<MySQLRoleGrant> evaluate(@NotNull DBRProgressMonitor monitor) throws InvocationTargetException {
                    try {
                        List<RoleRow> roleRows = new ArrayList<>();
                        for (MySQLRole role : user.getDataSource().getRoles(monitor)) {
                            if (role != user) {
                                roleRows.add(new RoleRow(role));
                            }
                        }
                        List<MySQLRoleGrant> grants = user.getRoleGrants(monitor);
                        UIUtils.syncExec(() -> {
                            rows.clear();
                            rows.addAll(roleRows);
                        });
                        return grants;
                    } catch (DBException e) {
                        isLoaded = false;
                        throw new InvocationTargetException(e);
                    }
                }
            },
            pageControl.createRolesLoadVisualizer())
            .schedule();
    }

    @Override
    public void dispose() {
        DBECommandContext context = getEditorInput().getCommandContext();
        if (commandListener != null && context != null) {
            context.removeCommandListener(commandListener);
        }
        super.dispose();
    }

    @Override
    @Nullable
    protected PageControl getPageControl() {
        return pageControl;
    }

    @Override
    protected void processGrants(@Nullable List<MySQLGrant> grants) {
        // Privileges are shown on other pages
    }

    @NotNull
    @Override
    public RefreshResult refreshPart(@NotNull Object source, boolean force) {
        if (force) {
            // Read the roles again on the next activation
            isLoaded = false;
            changeCommand = null;
            UIUtils.asyncExec(this::activatePart);
            return RefreshResult.REFRESHED;
        }
        return RefreshResult.IGNORED;
    }

    private class PageControl extends UserPageControl {
        PageControl(@NotNull Composite parent) {
            super(parent);
        }

        ProgressVisualizer<List<MySQLRoleGrant>> createRolesLoadVisualizer() {
            return new ProgressVisualizer<>() {
                @Override
                public void completeLoading(@Nullable List<MySQLRoleGrant> grants) {
                    super.completeLoading(grants);
                    savedGrants = grants == null ? List.of() : List.copyOf(grants);
                    if (!rolesViewer.getControl().isDisposed()) {
                        rolesViewer.setInput(rows);
                    }
                    showGrants(savedGrants);
                    if (!rolesViewer.getControl().isDisposed()) {
                        // Columns are created without width: size them to the loaded rows
                        columnsController.repackColumns();
                    }
                }
            };
        }
    }

    private class RolesReflector implements DBECommandReflector<MySQLUser, MySQLCommandChangeRoles> {
        @Override
        public void redoCommand(@NotNull MySQLCommandChangeRoles command) {
            changeCommand = command;
            showGrants(command.getNewGrants());
        }

        @Override
        public void undoCommand(@NotNull MySQLCommandChangeRoles command) {
            changeCommand = null;
            showGrants(command.getOldGrants());
        }
    }

    private class CommandListener extends DBECommandAdapter {
        @Override
        public void onSave() {
            UIUtils.asyncExec(() -> {
                if (changeCommand != null) {
                    savedGrants = changeCommand.getNewGrants();
                    changeCommand = null;
                    // Granted roles are shown in the navigator tree
                    DBUtils.fireObjectRefresh(getDatabaseObject());
                }
            });
        }

        @Override
        public void onReset() {
            UIUtils.asyncExec(() -> {
                changeCommand = null;
                showGrants(savedGrants);
            });
        }
    }
}
