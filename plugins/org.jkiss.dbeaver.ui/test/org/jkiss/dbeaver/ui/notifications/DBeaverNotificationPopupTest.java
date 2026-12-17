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
package org.jkiss.dbeaver.ui.notifications;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.jkiss.code.NotNull;

/** Standalone SWT regression check. On macOS run with -XstartOnFirstThread. */
public class DBeaverNotificationPopupTest {
    public static void main(@NotNull String[] args) {
        Display display = new Display();
        try {
            Shell workbench = new Shell(display);
            workbench.setSize(400, 300);
            workbench.setVisible(true);
            checkPopup(workbench, true);
            workbench.setVisible(false);
            checkPopup(workbench, false);
        } finally {
            display.dispose();
        }
    }

    private static void checkPopup(@NotNull Shell workbench, boolean anchored) {
        DBeaverNotificationPopup popup = new DBeaverNotificationPopup(workbench.getDisplay(), workbench) {
            @NotNull
            @Override
            protected Control createContents(@NotNull Composite parent) {
                // Only the native shell is needed, without workbench images or notification content.
                return parent;
            }
        };
        try {
            popup.create();
            Shell shell = popup.getShell();
            if (shell.getParent() != (anchored ? workbench : null)) {
                throw new AssertionError("Unexpected notification parent");
            }
            boolean onTop = (shell.getStyle() & SWT.ON_TOP) != 0;
            if (onTop == anchored) {
                throw new AssertionError("Only standalone notifications should be always on top");
            }
        } finally {
            popup.close();
        }
    }
}
