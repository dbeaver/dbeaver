/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2027 DBeaver Corp and others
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

import org.eclipse.jface.preference.IPreferenceNode;
import org.eclipse.jface.preference.PreferenceManager;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.activities.WorkbenchActivityHelper;
import org.eclipse.ui.internal.dialogs.PreferenceNodeFilter;
import org.eclipse.ui.internal.dialogs.WorkbenchPreferenceDialog;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;

/** Opens the workbench preferences in a modeless dialog with the requested page selected. */
public class WizardDialogModeless extends WorkbenchPreferenceDialog {
    private static WizardDialogModeless openDialog;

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
        showPage(parentShell, pageId, null);
    }

    /** Restrict the preference tree to the given root and its descendants, or show all pages if the root is null. */
    public static void showPage(
        @Nullable Shell parentShell,
        @Nullable String pageId,
        @Nullable String rootPageId
    ) throws DBException {
        var pageFilter = rootPageId == null ? null : createPageFilter(rootPageId);
        var dialog = openDialog;
        boolean newDialog = dialog == null;
        if (newDialog) {
            dialog = new WizardDialogModeless(parentShell, pageId);
            dialog.create();
        } else {
            // Preference links may have restricted the shared dialog to a subset of pages.
            // showOnly requires non-null page IDs; remove only page restrictions, keeping capability and search filters.
            for (var filter : dialog.getTreeViewer().getFilters()) {
                if (filter instanceof PreferenceNodeFilter) {
                    dialog.getTreeViewer().removeFilter(filter);
                }
            }
            if (pageId != null) {
                if (dialog.findNodeMatching(pageId) == null) {
                    throw new DBException("Preference page not found: " + pageId);
                }
                dialog.setCurrentPageId(pageId);
            }
        }
        if (pageFilter != null) {
            dialog.getTreeViewer().addFilter(pageFilter);
        }
        if (newDialog) {
            dialog.open();
        } else {
            dialog.getShell().forceActive();
        }
    }

    @NotNull
    private static PreferenceNodeFilter createPageFilter(@NotNull String rootPageId) throws DBException {
        IPreferenceNode root = PlatformUI.getWorkbench().getPreferenceManager().find(rootPageId);
        if (root == null || WorkbenchActivityHelper.filterItem(root)) {
            throw new DBException("Preference page not found: " + rootPageId);
        }
        // PreferenceNodeFilter includes ancestors of matching pages, but not their children.
        PreferenceManager subtree = new PreferenceManager();
        subtree.addToRoot(root);
        return new PreferenceNodeFilter(subtree.getElements(PreferenceManager.PRE_ORDER).stream()
            .map(IPreferenceNode::getId)
            .toArray(String[]::new));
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
