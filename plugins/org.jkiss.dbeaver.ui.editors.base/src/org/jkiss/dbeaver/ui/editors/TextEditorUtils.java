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
package org.jkiss.dbeaver.ui.editors;

import org.eclipse.e4.ui.css.swt.theme.ITheme;
import org.eclipse.e4.ui.css.swt.theme.IThemeEngine;
import org.eclipse.swt.events.FocusEvent;
import org.eclipse.swt.events.FocusListener;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.ui.IWorkbenchPart;
import org.eclipse.ui.IWorkbenchPartSite;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.texteditor.AbstractTextEditor;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.Log;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * TextEditorUtils
 */
public class TextEditorUtils {

    private static final Log log = Log.getLog(TextEditorUtils.class);
    private static final String HOST_EDITOR_KEY_BINDINGS_SUPPRESSED = TextEditorUtils.class.getName() + ".hostEditorKeyBindingsSuppressed";

    private static Map<String, Integer> ACTION_TRANSLATE_MAP;

    public static Map<String, Integer> getTextEditorActionMap()
    {
        if (ACTION_TRANSLATE_MAP == null) {
            ACTION_TRANSLATE_MAP = new HashMap<>();
            FakeTextEditor.fillActionMap(ACTION_TRANSLATE_MAP );
        }
        return ACTION_TRANSLATE_MAP;
    }

    /**
     * Eclipse hack. Disables/enabled all key bindings in specified site's part. Works only if host editor is extender of
     * AbstractTextEditor Uses reflection because setActionActivation is private method
     * TODO: find better way to disable key bindings or prioritize event handling to widgets
     *
     * @param partSite workbench part site
     * @param enable enable or disable
     */
    public static void enableHostEditorKeyBindings(IWorkbenchPartSite partSite, boolean enable)
    {
        IWorkbenchPart part = partSite.getPart();
        if (part instanceof AbstractTextEditor hostEditor) {
            Control widget = hostEditor.getAdapter(Control.class);
            if (widget == null || widget.isDisposed()) {
                return;
            }
            try {
                Method activatorMethod = AbstractTextEditor.class.getDeclaredMethod("setActionActivation", Boolean.TYPE);
                activatorMethod.setAccessible(true);
                activatorMethod.invoke(hostEditor, enable);
            } catch (Throwable e) {
                log.warn("Can't disable text editor action activations",
                    e instanceof InvocationTargetException ite ? ite.getTargetException() : e);
            }
            //hostEditor.getEditorSite().getActionBarContributor().setActiveEditor(hostEditor);
        }
    }

    public static boolean areHostEditorKeyBindingsSuppressed(@NotNull IWorkbenchPart hostEditor) {
        Display display = Display.getCurrent();
        Control focusedControl = display == null ? null : display.getFocusControl();
        return focusedControl != null && focusedControl.getData(HOST_EDITOR_KEY_BINDINGS_SUPPRESSED) == hostEditor;
    }

    public static void enableHostEditorKeyBindingsSupport(@NotNull IWorkbenchPartSite partSite, @NotNull Control control) {
        if (!(partSite.getPart() instanceof AbstractTextEditor hostEditor)) {
            return;
        }

        Runnable restoreBindings = () -> {
            if (control.getData(HOST_EDITOR_KEY_BINDINGS_SUPPRESSED) == hostEditor) {
                control.setData(HOST_EDITOR_KEY_BINDINGS_SUPPRESSED, null);
                if (!PlatformUI.getWorkbench().isClosing()) {
                    enableHostEditorKeyBindings(partSite, true);
                }
            }
        };
        control.addFocusListener(new FocusListener() {
            @Override
            public void focusGained(@NotNull FocusEvent e) {
                if (control.getData(HOST_EDITOR_KEY_BINDINGS_SUPPRESSED) == null) {
                    control.setData(HOST_EDITOR_KEY_BINDINGS_SUPPRESSED, hostEditor);
                    enableHostEditorKeyBindings(partSite, false);
                }
            }

            @Override
            public void focusLost(@NotNull FocusEvent e) {
                restoreBindings.run();
            }
        });
        control.addDisposeListener(_ -> restoreBindings.run());
    }

    public static boolean isDarkThemeEnabled() {
        boolean isDark = false;
        IThemeEngine engine = PlatformUI.getWorkbench().getService(IThemeEngine.class);
        if (engine != null) {
            ITheme activeTheme = engine.getActiveTheme();
            if (activeTheme != null) {
                isDark = activeTheme.getId().contains("dark");
            }
        }
        return isDark;
    }

    private static class FakeTextEditor extends AbstractTextEditor {
        static void fillActionMap(Map<String, Integer> map) {
            for (AbstractTextEditor.IdMapEntry entry : AbstractTextEditor.ACTION_MAP) {
                map.put(entry.getActionId(), entry.getAction());
            }
        }
    }



}
