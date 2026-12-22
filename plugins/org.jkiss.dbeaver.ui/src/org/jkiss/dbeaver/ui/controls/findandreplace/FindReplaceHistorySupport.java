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
package org.jkiss.dbeaver.ui.controls.findandreplace;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.ui.internal.findandreplace.HistoryStore;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.preferences.UIPreferences;

import java.lang.reflect.Field;

/**
 * Applies the configurable find/replace history size to Eclipse's own find/replace UI.
 * <p>
 * Eclipse's find/replace overlay and dialog keep their search history in a {@link HistoryStore} whose size is
 * hardcoded to 15 and trimmed on every write. They share the stored history with DBeaver's {@link FindReplaceOverlay},
 * so without this support any search in a text editor cuts the shared history back to 15 entries.
 * There is no API to change that size, so the private size field of the Eclipse stores is raised by reflection
 * as soon as the focus enters one of the Eclipse find/replace controls (that is before anything is written).
 */
// Reflective access to the private Eclipse HistoryStore fields is the purpose of this class (see above)
@SuppressWarnings("PMD.AvoidAccessibilityAlteration")
public final class FindReplaceHistorySupport {

    private static final Log log = Log.getLog(FindReplaceHistorySupport.class);

    public static final int DEFAULT_HISTORY_SIZE = 15;
    public static final int MAX_HISTORY_SIZE = 1000;

    private static final String ECLIPSE_FIND_REPLACE_DIALOG_CLASS = "org.eclipse.ui.texteditor.FindReplaceDialog"; //$NON-NLS-1$
    private static final String ECLIPSE_HISTORY_TEXT_WRAPPER_CLASS = "org.eclipse.ui.internal.findandreplace.overlay.HistoryTextWrapper"; //$NON-NLS-1$
    private static final String HISTORY_SIZE_FIELD = "historySize"; //$NON-NLS-1$
    // Number of parents between an overlay history bar and the overlay part which holds both the search and the replace bar
    private static final int OVERLAY_BAR_DEPTH = 3;

    @Nullable
    private static Field historySizeField;
    private static boolean disabled;

    private FindReplaceHistorySupport() {
    }

    /**
     * Returns the configured number of find/replace history entries to keep.
     */
    public static int getHistorySize() {
        int size = DBWorkbench.getPlatform().getPreferenceStore().getInt(UIPreferences.FIND_REPLACE_HISTORY_SIZE);
        if (size <= 0) {
            return DEFAULT_HISTORY_SIZE;
        }
        return Math.min(size, MAX_HISTORY_SIZE);
    }

    public static void install(@NotNull Display display) {
        display.addFilter(SWT.FocusIn, FindReplaceHistorySupport::handleFocusIn);
    }

    private static void handleFocusIn(@NotNull Event event) {
        if (disabled || !(event.widget instanceof Control control) || control.isDisposed()) {
            return;
        }
        Object shellData = control.getShell().getData();
        if (shellData != null && ECLIPSE_FIND_REPLACE_DIALOG_CLASS.equals(shellData.getClass().getName())) {
            // JFace windows keep themselves in their shell data
            applyHistorySize(shellData, getHistorySize());
            return;
        }
        for (Control parent = control; parent != null; parent = parent.getParent()) {
            if (isHistoryTextWrapper(parent)) {
                // The overlay may write the replace history while the focus is in the search bar, so patch both bars
                Control overlayPart = parent;
                for (int i = 0; i < OVERLAY_BAR_DEPTH && overlayPart.getParent() != null; i++) {
                    overlayPart = overlayPart.getParent();
                }
                applyHistorySizeToBars(overlayPart, getHistorySize());
                return;
            }
        }
    }

    private static boolean isHistoryTextWrapper(@NotNull Control control) {
        return control instanceof HistoryTextWrapper
            || ECLIPSE_HISTORY_TEXT_WRAPPER_CLASS.equals(control.getClass().getName());
    }

    private static void applyHistorySizeToBars(@NotNull Control control, int size) {
        if (isHistoryTextWrapper(control)) {
            applyHistorySize(control, size);
        } else if (control instanceof Composite composite) {
            for (Control child : composite.getChildren()) {
                applyHistorySizeToBars(child, size);
            }
        }
    }

    /**
     * Sets the size of every history store referenced by the fields of the given object.
     */
    private static void applyHistorySize(@NotNull Object owner, int size) {
        try {
            for (Class<?> type = owner.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (HistoryStore.class.isAssignableFrom(field.getType())) {
                        field.setAccessible(true);
                        if (field.get(owner) instanceof HistoryStore store) {
                            getHistorySizeField().setInt(store, size);
                        }
                    }
                }
            }
        } catch (Throwable e) {
            // Eclipse internals have changed: keep the Eclipse default size from now on
            disabled = true;
            log.warn("Cannot change Eclipse find/replace history size", e);
        }
    }

    @NotNull
    private static Field getHistorySizeField() throws NoSuchFieldException {
        if (historySizeField == null) {
            Field field = HistoryStore.class.getDeclaredField(HISTORY_SIZE_FIELD);
            field.setAccessible(true);
            historySizeField = field;
        }
        return historySizeField;
    }
}
