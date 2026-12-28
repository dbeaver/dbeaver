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

import org.eclipse.jface.viewers.CellLabelProvider;
import org.eclipse.jface.viewers.CheckboxTableViewer;
import org.eclipse.jface.viewers.ICheckStateProvider;
import org.eclipse.jface.viewers.ViewerCell;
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
import org.jkiss.dbeaver.ui.controls.ListContentProvider;
import org.jkiss.dbeaver.ui.controls.ViewerColumnController;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.CommonUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Privilege table control
 */
public class PrivilegeTableControl extends Composite {

    private final boolean isStatic;

    private final CheckboxTableViewer tableViewer;
    private int descriptionWidth;
    private final Table privTable;

    private List<MySQLPrivilege> privileges;
    private List<MySQLObjectPrivilege> currentPrivileges = new ArrayList<>();
    private boolean showGrantOption = true;
    private final Composite buttonsPanel;

    /** Keep a few rows visible without sizing a scrollable page to the entire result set. */
    @NotNull
    public static GridData listLayoutData(@NotNull Table table) {
        GridData data = new GridData(GridData.FILL_BOTH);
        data.heightHint = table.getHeaderHeight() + 3 * table.getItemHeight();
        return data;
    }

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

        tableViewer = CheckboxTableViewer.newCheckList(privsGroup, SWT.BORDER | SWT.V_SCROLL | SWT.H_SCROLL | SWT.FULL_SELECTION);

        privTable = tableViewer.getTable();
        privTable.setHeaderVisible(true);
        privTable.setLinesVisible(true);
        GridData gd = listLayoutData(privTable);
        gd.widthHint = 1;
        privTable.setLayoutData(gd);

        ViewerColumnController<Object, Object> columnsController = new ViewerColumnController<>("MySQLPrivilegesEditor", tableViewer); //$NON-NLS-1$

        columnsController.addColumn(
            MySQLUIMessages.controls_privilege_table_column_privilege_name,
            MySQLUIMessages.controls_privilege_table_column_privilege_name_tip,
            SWT.LEFT, true, true, new CellLabelProvider() {
                @Override
                public void update(@NotNull ViewerCell cell) {
                    Object element = cell.getElement();
                    if (element instanceof MySQLObjectPrivilege) {
                        cell.setText(((MySQLObjectPrivilege) element).privilege.getName());
                    }
                }
            });

        columnsController.addColumn(
            MySQLUIMessages.controls_privilege_table_column_privilege_description,
            MySQLUIMessages.controls_privilege_table_column_privilege_description_tip,
            SWT.LEFT, true, true, new CellLabelProvider() {
                @Override
                public void update(@NotNull ViewerCell cell) {
                    Object element = cell.getElement();
                    if (element instanceof MySQLObjectPrivilege) {
                        cell.setText(((MySQLObjectPrivilege) element).privilege.getDescription());
                    }
                }
            });

        columnsController.createColumns(false);
        privTable.addListener(SWT.Resize, event -> resizeDescription());

        tableViewer.setContentProvider(new ListContentProvider());
        tableViewer.setCheckStateProvider(new ICheckStateProvider() {
            @Override
            public boolean isChecked(@NotNull Object element) {
                MySQLObjectPrivilege row = (MySQLObjectPrivilege) element;
                return row.enabled || row.partial;
            }

            @Override
            public boolean isGrayed(@NotNull Object element) {
                return ((MySQLObjectPrivilege) element).partial;
            }
        });
        tableViewer.addCheckStateListener(event -> {
            MySQLObjectPrivilege row = (MySQLObjectPrivilege) event.getElement();
            row.enabled = event.getChecked();
            row.partial = false;
            tableViewer.setGrayed(row, false);
            notifyPrivilegeCheck(row.privilege, row.enabled, row.enabled && row.privilege.isGrantOption(), false);
        });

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
        descriptionWidth = 0;
        this.privileges = new ArrayList<>(privs);
        if (!showGrantOption) {
            privileges.removeIf(MySQLPrivilege::isGrantOption);
            privileges.removeIf(p -> p.getName().equals(MySQLConstants.PRIVILEGE_USAGE_NAME));
            return;
        }
        boolean hasGrantOption = false;
        for (MySQLPrivilege privilege : privileges) {
            if (privilege.isGrantOption()) {
                hasGrantOption = true;
                break;
            }
        }
        if (!hasGrantOption) {
            // SHOW PRIVILEGES does not always list Grant Option for every supported object type.
            MySQLDataSource dataSource = null;
            if (!CommonUtils.isEmpty(privileges)) {
                dataSource = (MySQLDataSource) privileges.getFirst().getDataSource();
            }
            privileges.add(new MySQLPrivilege(
                dataSource,
                MySQLConstants.PRIVILEGE_GRANT_OPTION_NAME,
                "Databases,Tables,Functions,Procedures",
                MySQLUIMessages.controls_privilege_table_grant_option_description,
                MySQLPrivilege.Kind.DDL));
        }
        // Remove the "Usage" privilege - it has no real privileges.
        privileges.removeIf(p -> p.getName().equals(MySQLConstants.PRIVILEGE_USAGE_NAME));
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
                if (privilege.isGrantOption()) {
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
            if (privilege.isGrantOption()) {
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
        if (descriptionWidth == 0 && privTable.getColumnCount() == 2 && privTable.getItemCount() > 0) {
            // Measure only when the privilege types change, not on every resize or checkbox click.
            privTable.getColumn(0).pack();
            privTable.getColumn(1).pack();
            descriptionWidth = privTable.getColumn(1).getWidth();
            resizeDescription();
        }
    }

    private void resizeDescription() {
        if (descriptionWidth > 0 && privTable.getColumnCount() == 2) {
            int available = privTable.getClientArea().width - privTable.getColumn(0).getWidth();
            privTable.getColumn(1).setWidth(Math.max(available, descriptionWidth));
        }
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
