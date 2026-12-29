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
package org.jkiss.dbeaver.ui.controls;

import org.eclipse.jface.action.IMenuManager;
import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.action.Separator;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionEvent;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceListener;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.UIUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

public class VerticalFolder extends Canvas {

    private boolean isLeft;
    private List<VerticalButton> items = new ArrayList<>();
    private VerticalButton selectedItem;
    @Nullable
    private Color selectionBackground;
    private boolean checkCommandEnablement;

    private final String preferenceKey;
    private VerticalButtonFolderAppearance appearance = VerticalButtonFolderAppearance.VERTICAL;
    private String preferencePage;
    private BiConsumer<VerticalButton, IMenuManager> buttonMenu;

    public VerticalFolder(@NotNull Composite parent, int style) {
        // Embedded layout switches belong to the same toolbar as their parent folder.
        this(parent, style, parent instanceof VerticalFolder folder ? folder.preferenceKey : null);
    }

    public VerticalFolder(@NotNull Composite parent, int style, @Nullable String preferenceKey) {
        super(parent, style);
        this.preferenceKey = preferenceKey;

        this.isLeft = (style & SWT.LEFT) == SWT.LEFT;

        GridLayout gl = new GridLayout(1, true);
        gl.horizontalSpacing = 0;
        gl.verticalSpacing = 0;
        gl.marginHeight = 0;
        gl.marginWidth = 2;
        this.setLayout(gl);

        if (preferenceKey != null) {
            var store = DBWorkbench.getPlatform().getPreferenceStore();
            appearance = VerticalButtonFolderAppearance.read(store, preferenceKey);
            DBPPreferenceListener listener = event -> {
                if (preferenceKey.equals(event.getProperty())) {
                    UIUtils.asyncExec(() -> {
                        if (!isDisposed()) {
                            appearance = VerticalButtonFolderAppearance.read(store, preferenceKey);
                            layout(true);
                            requestLayout();
                            redraw();
                        }
                    });
                }
            };
            store.addPropertyChangeListener(listener);
            addDisposeListener(event -> store.removePropertyChangeListener(listener));
            installMenu(this);
        }
    }

    @NotNull
    public VerticalButtonFolderAppearance getAppearance() {
        return appearance;
    }

    public void setPreferencePage(@NotNull String preferencePage) {
        this.preferencePage = preferencePage;
    }

    public void setButtonMenu(@NotNull BiConsumer<VerticalButton, IMenuManager> buttonMenu) {
        this.buttonMenu = buttonMenu;
    }

    private void installMenu(@NotNull Control control) {
        if (preferenceKey == null) {
            return;
        }
        var menu = new MenuManager();
        menu.setRemoveAllWhenShown(true);
        menu.addMenuListener(manager -> {
            if (buttonMenu != null && control instanceof VerticalButton button) {
                buttonMenu.accept(button, manager);
                if (!manager.isEmpty()) {
                    manager.add(new Separator());
                }
            }
            appearance.contribute(manager, control, preferenceKey, preferencePage);
        });
        control.setMenu(menu.createContextMenu(control));
        control.addDisposeListener(event -> menu.dispose());
    }

    public boolean isLeft() {
        return isLeft;
    }

    public boolean isCheckCommandEnablement() {
        return checkCommandEnablement;
    }

    public void setCheckCommandEnablement(boolean checkCommandEnablement) {
        this.checkCommandEnablement = checkCommandEnablement;
    }

    @Override
    public Point computeSize(int wHint, int hHint, boolean changed) {
        Point size = super.computeSize(wHint, hHint, changed);
        return size;
    }

    public void addItem(@NotNull VerticalButton item) {
        items.add(item);
        installMenu(item);
    }

    public void setSelection(VerticalButton item) {
        selectedItem =  item;
        for (Control child : getChildren()) {
            child.redraw();
        }
        Event event = new Event();
        event.widget = this;
        notifyListeners(SWT.Selection, event);
    }

    public VerticalButton getSelection() {
        return selectedItem;
    }

    public void setSelectionBackground(@Nullable Color background) {
        selectionBackground = background;
        redraw();
    }

    @Nullable
    Color getSelectionBackground() {
        if (selectionBackground == null && getParent() instanceof VerticalFolder folder) {
            return folder.getSelectionBackground();
        }
        return selectionBackground;
    }

    public VerticalButton[] getItems() {
        return items.toArray(new VerticalButton[0]);
    }

    public int getItemCount() {
        return items.size();
    }

    public void removeItem(VerticalButton item) {
        this.items.remove(item);
    }

    public void removeAll() {
        UIUtils.disposeChildControls(this);
    }

    public void addVerticalGap() {
        var gap = UIUtils.createEmptyLabel(this, 1, 1);
        gap.setLayoutData(new GridData(GridData.FILL_VERTICAL));
        installMenu(gap);
    }

    public void addSelectionListener(SelectionListener listener) {
        addListener(SWT.Selection, event -> listener.widgetSelected(new SelectionEvent(event)));
    }

    @Override
    public void redraw() {
        super.redraw();

        for (VerticalButton b : items) {
            b.redraw();
        }
    }

    @Override
    public void setFont(Font font) {
        super.setFont(font);

        for (VerticalButton item : items) {
            item.setFont(font);
            item.layout(true, true);
        }
    }
}