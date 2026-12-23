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
package org.jkiss.dbeaver.ui.editors.notebook;

import org.eclipse.e4.core.services.events.IEventBroker;
import org.eclipse.e4.ui.css.swt.theme.IThemeEngine;
import org.eclipse.swt.widgets.Control;
import org.eclipse.ui.PlatformUI;
import org.jkiss.code.NotNull;
import org.osgi.service.event.EventHandler;

public final class NotebookTheme {
    private NotebookTheme() {
    }

    /** Refresh custom colors after Eclipse has applied the new theme to native controls. */
    public static void onChange(@NotNull Control owner, @NotNull Runnable refresh) {
        if (!PlatformUI.isWorkbenchRunning()) {
            return;
        }
        var broker = PlatformUI.getWorkbench().getService(IEventBroker.class);
        if (broker != null) {
            var display = owner.getDisplay();
            EventHandler listener = event -> display.asyncExec(() -> {
                if (!owner.isDisposed()) {
                    refresh.run();
                }
            });
            broker.subscribe(IThemeEngine.Events.THEME_CHANGED, listener);
            owner.addDisposeListener(event -> broker.unsubscribe(listener));
        }
    }
}
