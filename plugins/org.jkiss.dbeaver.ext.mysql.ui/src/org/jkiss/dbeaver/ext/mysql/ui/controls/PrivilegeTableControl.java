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
package org.jkiss.dbeaver.ext.mysql.ui.controls;

import org.eclipse.jface.viewers.*;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Table;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.mysql.MySQLConstants;
import org.jkiss.dbeaver.ext.mysql.model.MySQLDataSource;
import org.jkiss.dbeaver.ext.mysql.model.MySQLGrant;
import org.jkiss.dbeaver.ext.mysql.model.MySQLPrivilege;
import org.jkiss.dbeaver.ext.mysql.ui.internal.MySQLUIMessages;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.CustomCheckboxCellEditor;
import org.jkiss.dbeaver.ui.controls.ListContentProvider;
import org.jkiss.dbeaver.ui.controls.ViewerColumnController;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.CommonUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * Privilege table control
 */
public class PrivilegeTableControl extends Composite {
    // MySQL 8 has dozens of dynamic privileges: list them alphabetically, as the server reports them unordered
    static final Comparator<MySQLPrivilege> PRIVILEGE_NAME_ORDER =
        Comparator.comparing(MySQLPrivilege::getName, String.CASE_INSENSITIVE_ORDER);

    private final boolean isStatic;

    private final TableViewer tableViewer;
    private final ViewerColumnController<Object, Object> columnsController;
    private final Table privTable;

    private List<MySQLPrivilege> privileges;
    private List<MySQLObjectPrivilege> currentPrivileges = new ArrayList<>();
    private boolean showGrantOption = true;
    private final Composite buttonsPanel;

    public PrivilegeTableControl(@NotNull Composite parent, @NotNull String title, boolean isStatic) {
        super(parent, SWT.NONE);
        this.isStatic = isStatic;
        GridLayout gl = new GridLayout(1, false);
        gl.marginHeight = 0;
        gl.marginWidth = 0;
        gl.verticalSpacing = 0;
        gl.horizontalSpacing = 0;
        setLayout(gl);

        Composite privsGroup = UIUtils.createTitledComposite(this, title, 1, GridData.FILL_BOTH, 0, 2);

        tableViewer = new TableViewer(privsGroup, SWT.BORDER | SWT.UNDERLINE_SINGLE | SWT.V_SCROLL | SWT.H_SCROLL | SWT.FULL_SELECTION);

        privTable = tableViewer.getTable();
        privTable.setHeaderVisible(true);
        privTable.setLinesVisible(true);
        GridData gd = new GridData(GridData.FILL_BOTH);
        gd.minimumWidth = 300;
        privTable.setLayoutData(gd);

        columnsController = new ViewerColumnController<>("MySQLPrivilegesEditor", tableViewer); //$NON-NLS-1$

        columnsController.addColumn(
            MySQLUIMessages.controls_privilege_table_column_privilege_name,
            MySQLUIMessages.controls_privilege_table_column_privilege_name_tip,
            SWT.LEFT, true, true, new ColumnLabelProvider() {
                @Nullable
                @Override
                public String getText(@Nullable Object element) {
                    return element instanceof MySQLObjectPrivilege priv ? priv.privilege.getName() : null;
                }
            });

        columnsController.addColumn(
            MySQLUIMessages.controls_privilege_table_column_privilege_status,
            MySQLUIMessages.controls_privilege_table_column_privilege_status_tip,
            SWT.CENTER, true, true, false, null,
            new CellLabelProvider() {
                @Override
                public void update(@NotNull ViewerCell cell) {
                    Object element = cell.getElement();
                    if (element instanceof MySQLObjectPrivilege priv) {
                        // "[v]" - all selected objects have it, "[#]" - only some of them
                        cell.setText(priv.partial ? "[#]" : priv.enabled ? "[v]" : "[  ]"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
                    }
                }
            },
            new EditingSupport(tableViewer) {
                @Override
                protected @NotNull CellEditor getCellEditor(@NotNull Object element) {
                    return new CustomCheckboxCellEditor(tableViewer.getTable(), true);
                }

                @Override
                protected boolean canEdit(@NotNull Object element) {
                    return true;
                }

                @Override
                protected @NotNull Object getValue(@NotNull Object element) {
                    if (element instanceof MySQLObjectPrivilege elementPriv) {
                        // Partial state behaves like "checked": the first click clears the privilege
                        // on all selected objects, the next one grants it to all of them
                        return elementPriv.enabled || elementPriv.partial;
                    }
                    return false;
                }

                @Override
                protected void setValue(@NotNull Object element, @Nullable Object value) {
                    if (element instanceof MySQLObjectPrivilege elementPriv) {
                        boolean newValue = Boolean.TRUE.equals(value);
                        if (elementPriv.partial || elementPriv.enabled != newValue) { // handle double click on the box cell
                            elementPriv.partial = false;
                            elementPriv.enabled = newValue;
                            boolean withGrantOption = false;
                            if (elementPriv.enabled && elementPriv.privilege.getName().equals(MySQLConstants.PRIVILEGE_GRANT_OPTION_NAME)) {
                                withGrantOption = true;
                            }
                            notifyPrivilegeCheck(elementPriv.privilege, elementPriv.enabled, withGrantOption, false);
                            tableViewer.update(elementPriv, null);
                        }
                    }
                }
            });

        columnsController.addColumn(
            MySQLUIMessages.controls_privilege_table_column_privilege_description,
            MySQLUIMessages.controls_privilege_table_column_privilege_description_tip,
            SWT.LEFT, true, true, new ColumnLabelProvider() {
                @Nullable
                @Override
                public String getText(@Nullable Object element) {
                    return element instanceof MySQLObjectPrivilege priv ? priv.privilege.getDescription() : null;
                }
            });

        columnsController.createColumns(false);
        // Lets a click on the Privilege or Description header sort the rows
        tableViewer.setComparator(new ViewerColumnController.DefaultComparator());

        tableViewer.setContentProvider(new ListContentProvider());

        buttonsPanel = UIUtils.createComposite(privsGroup, 3);
        buttonsPanel.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));

        UIUtils.createPushButton(
            buttonsPanel, MySQLUIMessages.controls_privilege_table_push_button_check_all, null,
            SelectionListener.widgetSelectedAdapter(e -> {
                boolean continuesAction = false;
                for (MySQLObjectPrivilege userPrivilege : CommonUtils.safeCollection(currentPrivileges)) {
                    if (!userPrivilege.enabled || userPrivilege.partial) {
                        userPrivilege.enabled = true;
                        userPrivilege.partial = false;
                        notifyPrivilegeCheck(userPrivilege.privilege, true, userPrivilege.privilege.isGrantOption(), continuesAction);
                        continuesAction = true;
                    }
                }
                drawColumns(currentPrivileges);
            }));
        UIUtils.createPushButton(
            buttonsPanel, MySQLUIMessages.controls_privilege_table_push_button_clear_all, null,
            SelectionListener.widgetSelectedAdapter(e -> {
                boolean continuesAction = false;
                for (MySQLObjectPrivilege userPrivilege : CommonUtils.safeCollection(currentPrivileges)) {
                    if (userPrivilege.enabled || userPrivilege.partial) {
                        userPrivilege.enabled = false;
                        userPrivilege.partial = false;
                        notifyPrivilegeCheck(userPrivilege.privilege, false, false, continuesAction);
                        continuesAction = true;
                    }
                }
                drawColumns(currentPrivileges);
            }));
    }

    /**
     * Whether a privilege change event continues the user action of the previous event: "Check All" and
     * "Clear All" send one event per changed privilege, and listeners treat them as a single action.
     */
    public static boolean isContinuedAction(@NotNull Event event) {
        return event.index > 0;
    }

    private void notifyPrivilegeCheck(
        @NotNull MySQLPrivilege privilege,
        boolean checked,
        boolean withGrantOption,
        boolean continuesAction
    ) {
        Event event = new Event();
        event.detail = withGrantOption ? 2 : checked ? 1 : 0;
        event.index = continuesAction ? 1 : 0;
        event.widget = this;
        event.data = privilege;
        super.notifyListeners(SWT.Modify, event);
    }

    /**
     * Hides the "Grant Option" row. WITH GRANT OPTION is a single flag of the grant row, so a panel
     * shown next to another one covering the same grant (e.g. "Other" next to the table privileges
     * on schema level) must not expose it a second time.
     */
    public void setShowGrantOption(boolean showGrantOption) {
        this.showGrantOption = showGrantOption;
    }

    public void fillPrivileges(@NotNull List<MySQLPrivilege> privs) {
        this.privileges = new ArrayList<>(privs);
        if (!showGrantOption) {
            privileges.removeIf(p -> p.getName().equalsIgnoreCase(MySQLConstants.PRIVILEGE_GRANT_OPTION_NAME));
            privileges.removeIf(p -> p.getName().equals(MySQLConstants.PRIVILEGE_USAGE_NAME));
            privileges.sort(PRIVILEGE_NAME_ORDER);
            return;
        }
        boolean hasGrantOption = false;
        for (MySQLPrivilege privilege : privileges) {
            if (privilege.getName().equalsIgnoreCase(MySQLConstants.PRIVILEGE_GRANT_OPTION_NAME)) {
                hasGrantOption = true;
                break;
            }
        }
        if (!hasGrantOption) {
            // Add "With Grant Option" manually. We will use this option to expand grant statements on the "WITH GRANT STATEMENT" string
            MySQLDataSource dataSource = null;
            if (!CommonUtils.isEmpty(privileges)) {
                dataSource = (MySQLDataSource) privileges.getFirst().getDataSource();
            }
            privileges.add(new MySQLPrivilege(
                dataSource,
                MySQLConstants.PRIVILEGE_GRANT_OPTION_NAME,
                "Databases,Tables,Functions,Procedures",
                "To give to other users those privileges you possess",
                MySQLPrivilege.Kind.DDL));
        }
        // Remove the "Usage" privilege - it has no real privileges.
        privileges.removeIf(p -> p.getName().equals(MySQLConstants.PRIVILEGE_USAGE_NAME));
        privileges.sort(PRIVILEGE_NAME_ORDER);
    }

    public void fillGrants(@Nullable List<MySQLGrant> grants, boolean editable) {
        // Other Privileges table must be disabled if table is in focus
        privTable.setEnabled(editable);
        buttonsPanel.setEnabled(editable);
        fillGrants(grants);
    }

    public void fillGrants(@Nullable List<MySQLGrant> grants) {
        if (CommonUtils.isEmpty(privileges)) {
            return;
        }

        currentPrivileges = new ArrayList<>();

        if (CommonUtils.isEmpty(grants)) {
            // Create simple privileges list
            for (MySQLPrivilege privilege : privileges) {
                currentPrivileges.add(new MySQLObjectPrivilege(privilege, false));
            }
            drawColumns(currentPrivileges);
            return;
        }

        boolean privilegeEnabled;
        for (MySQLPrivilege privilege : privileges) {
            privilegeEnabled = false;
            for (MySQLGrant grant : grants) {
                if (isStatic && !grant.isStatic()) {
                    continue;
                }
                if (privilege.getName().equalsIgnoreCase(MySQLConstants.PRIVILEGE_GRANT_OPTION_NAME)) {
                    if (grant.isGrantOption()) {
                        // WITH GRANT OPTION is enabled only in this case
                        privilegeEnabled = true;
                        break;
                    }
                } else if (grant.isAllPrivileges() || ArrayUtils.contains(grant.getPrivileges(), privilege)) {
                    privilegeEnabled = true;
                    break;
                }
            }
            if (privilegeEnabled) {
                currentPrivileges.add(new MySQLObjectPrivilege(privilege, true));
            } else {
                currentPrivileges.add(new MySQLObjectPrivilege(privilege, false));
            }
        }

        drawColumns(currentPrivileges);
    }

    /**
     * Fills the table with an explicit check state per privilege (used for column-level privileges
     * where the check state is not derivable from the grant privilege list directly).
     */
    public void fillCheckedPrivileges(@Nullable Collection<MySQLPrivilege> enabled, boolean grantOption, boolean editable) {
        fillCheckedPrivileges(enabled, null, grantOption, false, editable);
    }

    /**
     * Fills the table with tri-state checks: privileges from the partial set (held by only a part
     * of the selected objects) are shown as a filled box.
     */
    public void fillCheckedPrivileges(
        @Nullable Collection<MySQLPrivilege> enabled,
        @Nullable Collection<MySQLPrivilege> partial,
        boolean grantOption,
        boolean grantOptionPartial,
        boolean editable
    ) {
        privTable.setEnabled(editable);
        buttonsPanel.setEnabled(editable);
        if (CommonUtils.isEmpty(privileges)) {
            return;
        }
        currentPrivileges = new ArrayList<>();
        for (MySQLPrivilege privilege : privileges) {
            boolean checked;
            boolean partialState;
            if (privilege.getName().equalsIgnoreCase(MySQLConstants.PRIVILEGE_GRANT_OPTION_NAME)) {
                checked = grantOption;
                partialState = grantOptionPartial;
            } else {
                checked = enabled != null && enabled.contains(privilege);
                partialState = partial != null && partial.contains(privilege);
            }
            currentPrivileges.add(new MySQLObjectPrivilege(privilege, checked, partialState));
        }
        drawColumns(currentPrivileges);
    }

    private void drawColumns(@Nullable List<?> objects) {
        tableViewer.setInput(objects);
        tableViewer.refresh();
        columnsController.repackColumns();
    }

    public void checkPrivilege(@NotNull MySQLPrivilege privilege, boolean grant) {
        for (MySQLObjectPrivilege basePrivilege : currentPrivileges) {
            if (basePrivilege.privilege == privilege) {
                basePrivilege.enabled = grant;
                basePrivilege.partial = false;
            }
        }
        drawColumns(currentPrivileges);
    }

    private static class MySQLObjectPrivilege {

        private final MySQLPrivilege privilege;
        private boolean enabled;
        // Multi-selection: some of the selected objects have the privilege, others don't
        private boolean partial;

        MySQLObjectPrivilege(@NotNull MySQLPrivilege privilege, boolean enabled) {
            this(privilege, enabled, false);
        }

        MySQLObjectPrivilege(@NotNull MySQLPrivilege privilege, boolean enabled, boolean partial) {
            this.privilege = privilege;
            this.enabled = enabled;
            this.partial = partial;
        }
    }

}
