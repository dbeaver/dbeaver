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
package org.jkiss.dbeaver.ui.editors.sql;

import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.IPropertyListener;
import org.eclipse.ui.IWorkbenchPartConstants;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.contexts.IContextService;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ui.css.CSSUtils;
import org.jkiss.dbeaver.ui.editors.sql.internal.SQLEditorMessages;

/**
 * Top-level window which hosts the results panel of a {@link SQLEditor}.
 * <p>
 * The editor's result tab folder is moved (reparented) into this window, so all result containers,
 * tabs and viewers keep working as before. When the window is closed the folder is moved back.
 * The window lives only as long as the editor and is not restored between sessions.
 */
final class SQLResultsDetachedWindow {

    private static final Log log = Log.getLog(SQLResultsDetachedWindow.class);

    // Initial window size relative to the workbench window
    private static final int INITIAL_SIZE_PERCENT = 60;
    // Initial window offset from the workbench window's top-left corner
    private static final int INITIAL_OFFSET = 40;

    @NotNull
    private final SQLEditor editor;
    @NotNull
    private final CTabFolder resultTabs;
    @NotNull
    private final Composite originalParent;
    @NotNull
    private final Runnable onClose;
    @NotNull
    private final Shell shell;
    @NotNull
    private final IPropertyListener titleListener;
    private boolean closed;

    /**
     * @param editor     owning editor
     * @param resultTabs result tab folder to move into the window
     * @param onClose    called after the folder was returned to its original parent (or the window was disposed)
     */
    SQLResultsDetachedWindow(@NotNull SQLEditor editor, @NotNull CTabFolder resultTabs, @NotNull Runnable onClose) {
        this.editor = editor;
        this.resultTabs = resultTabs;
        this.originalParent = resultTabs.getParent();
        this.onClose = onClose;

        // A top-level window (no parent shell) so it gets its own taskbar entry
        // and does not stay on top of the workbench window
        this.shell = new Shell(resultTabs.getDisplay(), SWT.SHELL_TRIM);
        this.shell.setLayout(new FillLayout());
        CSSUtils.markConnectionTypeColor(shell);
        updateTitle();

        this.titleListener = (source, propId) -> {
            if (propId == IWorkbenchPartConstants.PROP_TITLE && !shell.isDisposed()) {
                updateTitle();
            }
        };
        editor.addPropertyListener(titleListener);

        // Closing the window returns the results panel to the editor
        shell.addListener(SWT.Close, event -> {
            event.doit = false;
            close();
        });
    }

    @NotNull
    Shell getShell() {
        return shell;
    }

    /**
     * Moves the results folder into the window and shows it.
     *
     * @return false if the folder could not be moved (the window is disposed then)
     */
    boolean open() {
        if (!resultTabs.setParent(shell)) {
            log.warn("Results panel can't be moved into a separate window on this platform");
            disposeWindow();
            return false;
        }
        registerKeyBindings();
        setInitialBounds();
        shell.layout(true, true);
        shell.open();
        return true;
    }

    /**
     * Shows the window above other windows without moving keyboard focus into it.
     */
    void reveal() {
        if (closed || shell.isDisposed()) {
            return;
        }
        if (shell.getMinimized()) {
            shell.setMinimized(false);
        }
        if (!shell.isVisible()) {
            shell.setVisible(true);
        }
        shell.moveAbove(null);
    }

    void setFocus() {
        if (!closed && !shell.isDisposed()) {
            shell.forceActive();
        }
    }

    /**
     * Returns the results folder to its original parent and closes the window.
     * If the original parent is already disposed the folder is disposed with the window.
     */
    void close() {
        if (closed) {
            return;
        }
        if (!resultTabs.isDisposed() && !originalParent.isDisposed() && !resultTabs.setParent(originalParent)) {
            // Keep the window open, otherwise the results would be disposed together with it
            log.error("Can't return results panel to the SQL editor");
            return;
        }
        disposeWindow();
        onClose.run();
    }

    private void disposeWindow() {
        closed = true;
        editor.removePropertyListener(titleListener);
        if (!shell.isDisposed()) {
            IContextService contextService = PlatformUI.getWorkbench().getService(IContextService.class);
            if (contextService != null) {
                contextService.unregisterShell(shell);
            }
            shell.dispose();
        }
    }

    private void updateTitle() {
        shell.setText(NLS.bind(SQLEditorMessages.sql_editor_results_window_title, editor.getTitle()));
        // The editor fires a title change while its previous (already disposed) icon is still set,
        // the new icon follows with another title change event
        Image image = editor.getTitleImage();
        if (image != null && !image.isDisposed()) {
            shell.setImage(image);
        }
    }

    /**
     * Registers the window as a workbench window for the key binding service,
     * so that SQL editor and result set key bindings work while it is focused.
     */
    private void registerKeyBindings() {
        IContextService contextService = PlatformUI.getWorkbench().getService(IContextService.class);
        if (contextService != null) {
            contextService.registerShell(shell, IContextService.TYPE_WINDOW);
        }
    }

    private void setInitialBounds() {
        Rectangle workbenchBounds = editor.getSite().getShell().getBounds();
        shell.setBounds(
            workbenchBounds.x + INITIAL_OFFSET,
            workbenchBounds.y + INITIAL_OFFSET,
            workbenchBounds.width * INITIAL_SIZE_PERCENT / 100,
            workbenchBounds.height * INITIAL_SIZE_PERCENT / 100
        );
    }
}
