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
package org.jkiss.dbeaver.ui.macos;

import org.eclipse.swt.SWT;
import org.eclipse.swt.internal.cocoa.NSApplication;
import org.eclipse.swt.internal.cocoa.NSEvent;
import org.eclipse.swt.internal.cocoa.OS;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

/**
 * Experimental workaround for toolbar menus dismissed on mouse release (#43336).
 * Defers mouse-down selections until their mouse-up has been dispatched, before opening a native menu.
 */
final class CocoaDropDownMenuWorkaround implements Listener {
    private static final int LEFT_MOUSE_BUTTON_MASK = 1;
    private static final int[] EVENT_TYPES = {SWT.Selection, SWT.MouseDown, SWT.MouseUp, SWT.KeyDown, SWT.Deactivate};

    @NotNull
    private final Display display;
    @Nullable
    private Event pendingSelection;
    private boolean replaying;
    private boolean disposed;

    CocoaDropDownMenuWorkaround(@NotNull Display display) {
        this.display = display;
        for (int eventType : EVENT_TYPES) {
            display.addFilter(eventType, this);
        }
        display.disposeExec(this::dispose);
    }

    @Override
    public void handleEvent(@NotNull Event event) {
        if (replaying) {
            return;
        }
        if (event.type == SWT.MouseUp) {
            Event selection = pendingSelection;
            if (event.button == 1 && selection != null) {
                // Finish native mouse-up processing before invoking listeners that open a menu.
                display.asyncExec(() -> dispatchSelection(selection));
            }
            return;
        }
        cancelPendingSelection();
        if (event.type != SWT.Selection
            || !(event.widget instanceof ToolItem item)
            || (item.getStyle() & SWT.DROP_DOWN) == 0
            || event.detail != SWT.ARROW
        ) {
            return;
        }
        NSEvent nativeEvent = NSApplication.sharedApplication().currentEvent();
        if (nativeEvent == null || nativeEvent.type() != OS.NSLeftMouseDown) {
            return;
        }

        // Even if the button is already physically up, its native mouse-up may still be queued.
        // Preserve the selection event (including its location/data) and stop its original dispatch.
        pendingSelection = event;
        event.type = SWT.None;
    }

    private void dispatchSelection(@NotNull Event selection) {
        if (disposed || pendingSelection != selection) {
            return;
        }
        ToolItem item = (ToolItem) selection.widget;
        if (item.isDisposed()) {
            cancelPendingSelection();
            return;
        }
        ToolBar toolbar = item.getParent();
        if (!item.isEnabled()
            || display.getActiveShell() != toolbar.getShell()
            || toolbar.getItem(toolbar.toControl(display.getCursorLocation())) != item
            || (NSEvent.pressedMouseButtons() & LEFT_MOUSE_BUTTON_MASK) != 0
        ) {
            cancelPendingSelection();
            return;
        }
        pendingSelection = null;
        replaying = true;
        try {
            item.notifyListeners(SWT.Selection, selection);
        } finally {
            replaying = false;
        }
    }

    private void cancelPendingSelection() {
        pendingSelection = null;
    }

    void dispose() {
        if (!disposed) {
            disposed = true;
            cancelPendingSelection();
            for (int eventType : EVENT_TYPES) {
                display.removeFilter(eventType, this);
            }
        }
    }
}
