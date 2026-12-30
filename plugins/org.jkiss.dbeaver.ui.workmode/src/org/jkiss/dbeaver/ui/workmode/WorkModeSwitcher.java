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
package org.jkiss.dbeaver.ui.workmode;

import jakarta.annotation.PostConstruct;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;
import org.eclipse.ui.IPerspectiveDescriptor;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.PerspectiveAdapter;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.UIIcon;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.perspective.DBeaverPerspective;
import org.jkiss.dbeaver.ui.workmode.internal.WorkModeMessages;

public final class WorkModeSwitcher {

    private IWorkbenchWindow window;
    private ToolBar toolbar;

    private static boolean isAIFirst(@Nullable IPerspectiveDescriptor perspective) {
        return perspective != null && AIFirstPerspective.ID.equals(perspective.getId());
    }

    @PostConstruct
    public void createControls(@NotNull Composite parent, @NotNull IWorkbenchWindow window) {
        this.window = window;
        var registry = window.getWorkbench().getPerspectiveRegistry();
        var sql = registry.findPerspectiveWithId(DBeaverPerspective.PERSPECTIVE_ID);
        var ai = registry.findPerspectiveWithId(AIFirstPerspective.ID);
        if (sql == null || ai == null) {
            return;
        }

        var container = UIUtils.createPlaceholder(parent, 1);
        ((GridLayout) container.getLayout()).marginRight = 10;
        toolbar = new ToolBar(container, SWT.FLAT | SWT.RIGHT);
        var button = new ToolItem(toolbar, SWT.DROP_DOWN);
        var menu = new Menu(toolbar);
        toolbar.setMenu(menu);
        var sqlItem = addMode(menu, WorkModeMessages.work_mode_sql, sql);
        var aiItem = addMode(menu, ai.getLabel(), ai);
        var aiIcon = JFaceResources.managerFor(toolbar).get(ai.getImageDescriptor());

        var listener = new PerspectiveAdapter() {
            @Override
            public void perspectiveActivated(@NotNull IWorkbenchPage page, @NotNull IPerspectiveDescriptor perspective) {
                update(perspective);
            }

            void update(@Nullable IPerspectiveDescriptor perspective) {
                boolean aiFirst = isAIFirst(perspective);
                sqlItem.setSelection(!aiFirst);
                aiItem.setSelection(aiFirst);
                button.setText(aiFirst ? aiItem.getText() : sqlItem.getText());
                button.setImage(aiFirst ? aiIcon : DBeaverIcons.getImage(UIIcon.SQL_SCRIPT));
                toolbar.requestLayout();
            }
        };
        var page = window.getActivePage();
        listener.update(page == null ? null : page.getPerspective());
        window.addPerspectiveListener(listener);
        toolbar.addDisposeListener(event -> window.removePerspectiveListener(listener));

        button.addListener(SWT.Selection, event -> {
            toolbar.setFocus();
            menu.setLocation(toolbar.toDisplay(0, toolbar.getSize().y));
            menu.setVisible(true);
        });
    }

    @NotNull
    private MenuItem addMode(@NotNull Menu menu, @NotNull String label, @NotNull IPerspectiveDescriptor perspective) {
        var item = new MenuItem(menu, SWT.RADIO);
        item.setText(label);
        item.addListener(SWT.Selection, event -> {
            if (item.getSelection()) {
                switchPerspective(perspective);
            }
        });
        return item;
    }

    private void switchPerspective(@NotNull IPerspectiveDescriptor perspective) {
        var page = window.getActivePage();
        if (page == null || perspective.equals(page.getPerspective())) {
            return;
        }
        page.setPerspective(perspective);
        // Restore focus after Eclipse activates the new perspective.
        UIUtils.asyncExec(() -> {
            if (!toolbar.isDisposed()) {
                toolbar.setFocus();
            }
        });
    }
}
