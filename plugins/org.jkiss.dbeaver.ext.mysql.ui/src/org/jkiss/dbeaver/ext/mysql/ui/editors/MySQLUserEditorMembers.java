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

import org.eclipse.jface.viewers.CellLabelProvider;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.jface.viewers.ViewerCell;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Table;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.mysql.model.MySQLGrant;
import org.jkiss.dbeaver.ext.mysql.model.MySQLRoleGrant;
import org.jkiss.dbeaver.ext.mysql.model.MySQLUser;
import org.jkiss.dbeaver.ext.mysql.ui.internal.MySQLUIMessages;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.load.DatabaseLoadService;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.LoadingJob;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.ListContentProvider;
import org.jkiss.dbeaver.ui.controls.ViewerColumnController;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;

/**
 * Users and roles that have this role (read only: roles are granted on the grantee's Roles page).
 * Double-click opens the member.
 */
public class MySQLUserEditorMembers extends MySQLUserEditorAbstract {

    private static final String CHECKED_TEXT = "[v]"; //$NON-NLS-1$
    private static final String UNCHECKED_TEXT = "[  ]"; //$NON-NLS-1$

    private PageControl pageControl;
    private TableViewer membersViewer;
    private ViewerColumnController<Object, Object> columnsController;
    private boolean isLoaded;

    /**
     * A member account and how this role is granted to it
     */
    private record MemberRow(@NotNull MySQLUser member, boolean adminOption, boolean defaultRole) {
    }

    @Override
    public void createPartControl(@NotNull Composite parent) {
        pageControl = new PageControl(parent);

        Composite container = UIUtils.createPlaceholder(pageControl, 1, 5);
        container.setLayoutData(new GridData(GridData.FILL_BOTH));

        membersViewer = new TableViewer(container, SWT.BORDER | SWT.V_SCROLL | SWT.H_SCROLL | SWT.FULL_SELECTION);
        Table table = membersViewer.getTable();
        table.setHeaderVisible(true);
        table.setLinesVisible(true);
        table.setLayoutData(new GridData(GridData.FILL_BOTH));

        columnsController = new ViewerColumnController<>("MySQLUserMembersEditor", membersViewer); //$NON-NLS-1$
        columnsController.addColumn(
            MySQLUIMessages.editors_user_editor_members_column_member,
            MySQLUIMessages.editors_user_editor_members_column_member,
            SWT.LEFT, true, true, new CellLabelProvider() {
                @Override
                public void update(@NotNull ViewerCell cell) {
                    MySQLUser member = ((MemberRow) cell.getElement()).member();
                    cell.setText(member.getName());
                    cell.setImage(DBeaverIcons.getImage(member.isRole() ? DBIcon.TREE_USER_GROUP : DBIcon.TREE_USER));
                }
            });
        columnsController.addColumn(
            MySQLUIMessages.editors_user_editor_roles_column_admin,
            MySQLUIMessages.editors_user_editor_roles_column_admin_tip,
            SWT.CENTER, true, true, new CellLabelProvider() {
                @Override
                public void update(@NotNull ViewerCell cell) {
                    cell.setText(((MemberRow) cell.getElement()).adminOption() ? CHECKED_TEXT : UNCHECKED_TEXT);
                }
            });
        columnsController.addColumn(
            MySQLUIMessages.editors_user_editor_roles_column_default,
            getDatabaseObject().getDataSource().isMariaDB()
                ? MySQLUIMessages.editors_user_editor_roles_column_default_tip_mariadb
                : MySQLUIMessages.editors_user_editor_roles_column_default_tip,
            SWT.CENTER, true, true, new CellLabelProvider() {
                @Override
                public void update(@NotNull ViewerCell cell) {
                    cell.setText(((MemberRow) cell.getElement()).defaultRole() ? CHECKED_TEXT : UNCHECKED_TEXT);
                }
            });
        columnsController.createColumns(false);
        membersViewer.setContentProvider(new ListContentProvider());
        membersViewer.addDoubleClickListener(event -> {
            if (event.getSelection() instanceof IStructuredSelection selection
                && selection.getFirstElement() instanceof MemberRow row) {
                DBWorkbench.getPlatformUI().openEntityEditor(row.member());
            }
        });

        pageControl.createProgressPanel();
    }

    @Override
    public void activatePart() {
        if (isLoaded) {
            return;
        }
        isLoaded = true;
        MySQLUser role = getDatabaseObject();
        LoadingJob.createService(
            new DatabaseLoadService<List<MemberRow>>(MySQLUIMessages.editors_user_editor_members_load_members, role.getDataSource()) {
                @Override
                public List<MemberRow> evaluate(@NotNull DBRProgressMonitor monitor) throws InvocationTargetException {
                    try {
                        List<MemberRow> rows = new ArrayList<>();
                        for (MySQLUser member : role.getMembers(monitor)) {
                            // The admin and default flags are stored with the member's grant of this role
                            MySQLRoleGrant roleGrant = null;
                            for (MySQLRoleGrant grant : member.getRoleGrants(monitor)) {
                                if (grant.getRole() == role) {
                                    roleGrant = grant;
                                    break;
                                }
                            }
                            rows.add(new MemberRow(
                                member,
                                roleGrant != null && roleGrant.isAdminOption(),
                                roleGrant != null && roleGrant.isDefaultRole()));
                        }
                        return rows;
                    } catch (DBException e) {
                        isLoaded = false;
                        throw new InvocationTargetException(e);
                    }
                }
            },
            pageControl.createMembersLoadVisualizer())
            .schedule();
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
            isLoaded = false;
            getDatabaseObject().clearMembersCache();
            UIUtils.asyncExec(this::activatePart);
            return RefreshResult.REFRESHED;
        }
        return RefreshResult.IGNORED;
    }

    private class PageControl extends UserPageControl {
        PageControl(@NotNull Composite parent) {
            super(parent);
        }

        ProgressVisualizer<List<MemberRow>> createMembersLoadVisualizer() {
            return new ProgressVisualizer<>() {
                @Override
                public void completeLoading(@Nullable List<MemberRow> rows) {
                    super.completeLoading(rows);
                    if (membersViewer.getControl().isDisposed()) {
                        return;
                    }
                    membersViewer.setInput(rows == null ? List.of() : rows);
                    // Columns are created without width: size them to the loaded rows
                    columnsController.repackColumns();
                }
            };
        }
    }
}
