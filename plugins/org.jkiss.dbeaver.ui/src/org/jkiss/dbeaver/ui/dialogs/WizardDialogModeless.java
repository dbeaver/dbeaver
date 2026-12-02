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
package org.jkiss.dbeaver.ui.dialogs;

import org.eclipse.jface.preference.PreferenceManager;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.activities.WorkbenchActivityHelper;
import org.eclipse.ui.internal.WorkbenchMessages;
import org.eclipse.ui.internal.dialogs.PreferenceNodeFilter;
import org.eclipse.ui.internal.dialogs.WorkbenchPreferenceDialog;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;

/** Opens the workbench preferences in a modeless dialog with the requested page selected. */
public class WizardDialogModeless extends WorkbenchPreferenceDialog {
    private static WizardDialogModeless openDialog;
    @Nullable
    private PreferenceNodeFilter pageFilter;
    @Nullable
    private String unfilteredTitle;

    public WizardDialogModeless(@Nullable Shell parentShell, @Nullable String pageId) throws DBException {
        super(parentShell, getWorkbenchPreferenceManager(pageId));
        setShellStyle(SWT.DIALOG_TRIM | SWT.RESIZE | SWT.MAX | SWT.MODELESS);
        setBlockOnOpen(false);
        if (pageId != null) {
            setSelectedNode(pageId);
        }
    }

    @NotNull
    private static PreferenceManager getWorkbenchPreferenceManager(@Nullable String pageId) throws DBException {
        PreferenceManager manager = PlatformUI.getWorkbench().getPreferenceManager();
        // Validate before the superclass registers this dialog as the workbench singleton.
        if (pageId != null && manager.getElements(PreferenceManager.PRE_ORDER).stream().noneMatch(
            node -> pageId.equals(node.getId()) && !WorkbenchActivityHelper.filterItem(node)
        )) {
            throw new DBException("Preference page not found: " + pageId);
        }
        return manager;
    }

    public static void showPage(@Nullable Shell parentShell, @Nullable String pageId) throws DBException {
        var dialog = openDialog;
        if (dialog == null) {
            dialog = new WizardDialogModeless(parentShell, pageId);
            dialog.open();
        } else {
            // Preference links may have restricted the shared dialog to a subset of pages.
            dialog.showOnly(null);
            if (pageId != null) {
                if (dialog.findNodeMatching(pageId) == null) {
                    throw new DBException("Preference page not found: " + pageId);
                }
                dialog.setCurrentPageId(pageId);
            }
            dialog.getShell().forceActive();
        }
    }

    @Override
    public void showOnly(@Nullable String[] filteredIds) {
        // The superclass cannot clear restrictions, and its filtered-tree bookkeeping is private.
        // Own both the restriction and its title so repeated preference links cannot leave stale state.
        if (pageFilter != null) {
            getTreeViewer().removeFilter(pageFilter);
            pageFilter = null;
        }
        if (unfilteredTitle != null) {
            getShell().setText(unfilteredTitle);
            unfilteredTitle = null;
        }
        if (filteredIds != null && filteredTree != null) {
            unfilteredTitle = getShell().getText();
            pageFilter = new PreferenceNodeFilter(filteredIds);
            getTreeViewer().addFilter(pageFilter);
            getShell().setText(NLS.bind(WorkbenchMessages.FilteredTree_FilteredDialogTitle, unfilteredTitle));
        }
    }

    @Override
    protected void configureShell(@NotNull Shell shell) {
        super.configureShell(shell);
        openDialog = this;
        shell.addDisposeListener(event -> {
            if (openDialog == this) {
                openDialog = null;
            }
        });
    }
}
