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
package org.jkiss.dbeaver.ui.ai.chat.controls;

import org.eclipse.swt.SWT;
import org.eclipse.swt.accessibility.*;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.jkiss.code.NotNull;

/** Keyboard and accessibility support for the painted buttons in the chat composer. */
final class AIChatButton extends Canvas {
    private String actionName;
    private boolean pressed;
    private boolean hovered;

    AIChatButton(@NotNull Composite parent, @NotNull String name, @NotNull String actionName, @NotNull Runnable action) {
        super(parent, SWT.DOUBLE_BUFFERED);
        setActionName(name, actionName);
        setCursor(getDisplay().getSystemCursor(SWT.CURSOR_HAND));
        final Runnable activate = () -> {
            if (isEnabled()) {
                action.run();
            }
        };
        addListener(SWT.MouseEnter, event -> {
            hovered = true;
            redraw();
        });
        addListener(SWT.MouseExit, event -> {
            hovered = false;
            redraw();
        });
        addListener(SWT.MouseDown, event -> {
            if (event.button == 1) {
                pressed = true;
                setFocus();
            }
        });
        addListener(SWT.MouseUp, event -> {
            if (event.button == 1 && pressed) {
                pressed = false;
                if (getClientArea().contains(event.x, event.y)) {
                    activate.run();
                }
            }
        });
        addListener(SWT.KeyDown, event -> {
            if (event.stateMask == 0 && (event.keyCode == SWT.CR || event.keyCode == SWT.KEYPAD_CR || event.keyCode == SWT.SPACE)) {
                activate.run();
            }
        });
        addTraverseListener(event -> {
            if (event.detail == SWT.TRAVERSE_TAB_NEXT || event.detail == SWT.TRAVERSE_TAB_PREVIOUS) {
                event.doit = true;
            }
        });
        addListener(SWT.FocusIn, event -> redraw());
        addListener(SWT.FocusOut, event -> redraw());
        getAccessible().addAccessibleListener(new AccessibleAdapter() {
            @Override
            public void getName(@NotNull AccessibleEvent event) {
                event.result = getToolTipText();
            }
        });
        getAccessible().addAccessibleControlListener(new AccessibleControlAdapter() {
            @Override
            public void getRole(@NotNull AccessibleControlEvent event) {
                event.detail = ACC.ROLE_PUSHBUTTON;
            }
        });
        getAccessible().addAccessibleActionListener(new AccessibleActionAdapter() {
            @Override
            public void getActionCount(@NotNull AccessibleActionEvent event) {
                event.count = 1;
            }

            @Override
            public void getName(@NotNull AccessibleActionEvent event) {
                event.result = AIChatButton.this.actionName;
            }

            @Override
            public void doAction(@NotNull AccessibleActionEvent event) {
                if (event.index == 0 && isEnabled()) {
                    activate.run();
                    event.result = ACC.OK;
                }
            }
        });
    }

    void setActionName(@NotNull String name, @NotNull String actionName) {
        this.actionName = actionName;
        setToolTipText(name);
    }

    boolean isHovered() {
        return hovered && isEnabled();
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        redraw();
    }
}
