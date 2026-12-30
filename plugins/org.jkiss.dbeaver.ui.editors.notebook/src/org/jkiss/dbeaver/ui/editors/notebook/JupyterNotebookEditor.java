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

import com.google.gson.JsonParseException;
import org.eclipse.core.filesystem.EFS;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.Status;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.ui.IEditorInput;
import org.eclipse.ui.IEditorSite;
import org.eclipse.ui.ISaveablePart2;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.editors.text.EditorsUI;
import org.eclipse.ui.editors.text.TextFileDocumentProvider;
import org.eclipse.ui.ide.FileStoreEditorInput;
import org.eclipse.ui.part.EditorPart;
import org.eclipse.ui.part.FileEditorInput;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPContextProvider;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPEventListener;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.data.resultset.ResultSetSaveSettings;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.navigator.NavigatorResources;
import org.jkiss.dbeaver.model.runtime.DBRProgressListener;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.ui.UIServiceConnections;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.UIIcon;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.actions.DataSourcePropertyTester;
import org.jkiss.dbeaver.ui.controls.SelectDataSourceCombo;
import org.jkiss.dbeaver.ui.controls.resultset.IResultSetProvider;
import org.jkiss.dbeaver.ui.controls.resultset.ResultSetViewer;
import org.jkiss.dbeaver.ui.editors.EditorUtils;
import org.jkiss.dbeaver.ui.editors.IRevertableEditor;
import org.jkiss.dbeaver.ui.editors.StringEditorInput;
import org.jkiss.dbeaver.ui.editors.notebook.messages.NotebookMessages;
import org.jkiss.dbeaver.ui.editors.notebook.swt.JupyterNotebookWidget;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditorUtils;
import org.jkiss.dbeaver.ui.editors.sql.SQLPreferenceConstants;
import org.jkiss.dbeaver.ui.editors.sql.handlers.SQLNavigatorContext;
import org.jkiss.dbeaver.ui.editors.sql.internal.SQLEditorMessages;
import org.jkiss.dbeaver.utils.ResourceUtils;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

public final class JupyterNotebookEditor extends EditorPart
    implements NotebookHost, DBPContextProvider, ISaveablePart2, IRevertableEditor, IResultSetProvider {
    static final String ID = "org.jkiss.dbeaver.ui.editors.notebook.editor";

    private NotebookSqlEditor sqlEditor;
    private JupyterNotebookWidget view;
    private Button openSource;
    private String loadError;
    private JupyterNotebookDocument document;
    private String savedSource;
    private Composite content;
    private SelectDataSourceCombo connection;
    private DBPDataSourceContainer observedConnection;
    private ConnectionAttempt pendingConnection;
    private final DBPEventListener connectionListener = event -> {
        if (event.getObject() instanceof DBPDataSourceContainer source) {
            UIUtils.asyncExec(() -> {
                if (!connection.isDisposed() && source == observedConnection) {
                    refreshSqlConnection();
                }
            });
        }
    };
    private Button save;
    private boolean dirty;
    private final Map<NotebookCell, ResultSetViewer> dirtyResults = new LinkedHashMap<>();
    private NotebookResult activeResult;

    // Distinguish successive attempts even when both have no waiting SQL cells.
    private static final class ConnectionAttempt {
        private final List<DBRProgressListener> listeners = new ArrayList<>();

        void add(@Nullable DBRProgressListener listener) {
            if (listener != null) {
                listeners.add(listener);
            }
        }

        void finish(@NotNull IStatus status) {
            listeners.forEach(listener -> listener.onTaskFinished(status));
        }
    }

    @Override
    public void init(@NotNull IEditorSite site, @NotNull IEditorInput input) throws PartInitException {
        setSite(site);
        setInput(input);
        setPartName(input.getName());
        try {
            loadDocument(input);
        } catch (PartInitException e) {
            loadError = e.getMessage() == null ? NotebookMessages.invalid : e.getMessage();
        }
    }

    private void loadDocument(@NotNull IEditorInput input) throws PartInitException {
        try {
            String source;
            if (input instanceof StringEditorInput memoryInput) {
                source = memoryInput.getBuffer().toString();
            } else {
                Path path = EditorUtils.getPathFromInput(input);
                if (path == null) {
                    throw new PartInitException(NotebookMessages.invalid);
                }
                source = Files.readString(path);
                // TextFileDocumentProvider handles the UTF-8 signature separately from the document.
                if (source.startsWith("\uFEFF")) {
                    source = source.substring(1);
                }
            }
            document = new JupyterNotebookDocument(source);
            savedSource = source;
        } catch (IOException e) {
            throw new PartInitException(e.getLocalizedMessage(), e);
        } catch (JsonParseException | IllegalStateException | IllegalArgumentException |
                 ClassCastException | UnsupportedOperationException e) {
            throw new PartInitException(NotebookMessages.invalid, e);
        }
    }

    @Override
    public void createPartControl(@NotNull Composite parent) {
        if (document == null) {
            var layout = new GridLayout();
            layout.marginWidth = layout.marginHeight = 16;
            parent.setLayout(layout);
            var title = new Label(parent, SWT.NONE);
            title.setFont(JFaceResources.getHeaderFont());
            title.setText(getEditorInput().getName().replace("&", "&&"));
            var message = new Label(parent, SWT.WRAP);
            message.setText(loadError.replace("&", "&&"));
            message.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
            openSource = new Button(parent, SWT.PUSH);
            openSource.setText(NotebookMessages.openSource);
            openSource.addListener(SWT.Selection, event -> openSourceEditor());
            return;
        }
        parent.setLayout(new GridLayout(2, false));
        connection = new SelectDataSourceCombo(parent);
        connection.addProjectDataSources();
        connection.addSelectionListener(this::selectConnection);
        connection.addListener(SWT.Selection, event -> selectConnection(connection.getSelectedItem()));
        connection.addDisposeListener(event -> {
            if (observedConnection != null) {
                observedConnection.getRegistry().removeDataSourceListener(connectionListener);
            }
        });
        connection.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        connection.setToolTipText(NotebookMessages.connection);
        save = UIUtils.createPushButton(parent, NotebookMessages.save, DBeaverIcons.getImage(UIIcon.SAVE));
        save.setEnabled(isDirty());
        save.addListener(SWT.Selection, event -> getSite().getPage().saveEditor(this, false));
        content = new Composite(parent, SWT.NONE);
        content.setLayout(new FillLayout());
        content.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true, 2, 1));
        if (SQLEditorUtils.isAttachScriptsToConnections()) {
            applyConnection(EditorUtils.getInputDataSource(getEditorInput()));
        }
        view = new JupyterNotebookWidget(content, this);
        trackResultFocus();
    }

    private void trackResultFocus() {
        var display = content.getDisplay();
        var listener = new Listener() {
            private boolean selecting;

            @Override
            public void handleEvent(@NotNull Event event) {
                if (event.type == SWT.MouseUp && event.button == 1) {
                    selecting = false;
                }
                if (!(event.widget instanceof Control target) || !UIUtils.isParent(content, target) ||
                    target.getShell() != content.getShell()) {
                    return;
                }
                // Keep the target under the pointer until the grid or SQL preview has handled MouseUp.
                if (event.type == SWT.MouseDown && event.button == 1) {
                    selecting = true;
                    return;
                }
                boolean focusIn = event.type == SWT.FocusIn;
                if (!selecting && (focusIn || event.type == SWT.MouseUp && event.button == 1)) {
                    display.asyncExec(() -> {
                        // A presentation switch can briefly give focus to an ancestor of the old control.
                        if (!selecting && !target.isDisposed() && !content.isDisposed() &&
                            (!focusIn || target.isFocusControl())) {
                            activate(target);
                        }
                    });
                }
            }

            private void activate(@NotNull Control target) {
                var next = NotebookResult.findResult(target);
                if (activeResult == next) {
                    return;
                }
                if (activeResult != null) {
                    activeResult.setExpanded(false);
                }
                activeResult = next;
                if (activeResult != null) {
                    activeResult.setExpanded(true);
                }
            }
        };
        display.addFilter(SWT.FocusIn, listener);
        display.addFilter(SWT.MouseDown, listener);
        display.addFilter(SWT.MouseUp, listener);
        content.addDisposeListener(event -> {
            display.removeFilter(SWT.FocusIn, listener);
            display.removeFilter(SWT.MouseDown, listener);
            display.removeFilter(SWT.MouseUp, listener);
        });
    }

    private void openSourceEditor() {
        var page = getSite().getPage();
        try {
            page.openEditor(
                getEditorInput(), EditorsUI.DEFAULT_TEXT_EDITOR_ID, true, IWorkbenchPage.MATCH_INPUT | IWorkbenchPage.MATCH_ID
            );
        } catch (PartInitException e) {
            MessageDialog.openError(getSite().getShell(), NotebookMessages.error, e.getMessage());
        }
    }

    @NotNull
    JupyterNotebookWidget notebook() {
        return view;
    }

    void selectConnection(@Nullable DBPDataSourceContainer source) {
        if (observedConnection != source) {
            if (!confirmAllResultChanges()) {
                connection.select(observedConnection);
                return;
            }
            saveConnection(getEditorInput(), source);
        }
        applyConnection(source);
    }

    private void saveConnection(@NotNull IEditorInput input, @Nullable DBPDataSourceContainer source) {
        if (input instanceof StringEditorInput || !SQLEditorUtils.isAttachScriptsToConnections()) {
            return;
        }
        EditorUtils.setInputDataSource(input, new SQLNavigatorContext(source, null));
        var file = EditorUtils.getFileFromInput(input);
        var project = EditorUtils.getFileProject(input);
        if (file != null && project != null) {
            NavigatorResources.refreshNavigatorResource(project, file, this);
        }
    }

    private void applyConnection(@Nullable DBPDataSourceContainer source) {
        // The dialog can return connections created after this editor opened or from another project.
        if (source != null && !connection.getItems().contains(source)) {
            connection.addItem(source);
        }
        if (connection.getSelectedItem() != source) {
            connection.select(source);
        }
        if (observedConnection != source) {
            if (observedConnection != null) {
                observedConnection.getRegistry().removeDataSourceListener(connectionListener);
            }
            if (pendingConnection != null) {
                var attempt = pendingConnection;
                pendingConnection = null;
                attempt.finish(Status.CANCEL_STATUS);
            }
            observedConnection = source;
            if (source != null) {
                source.getRegistry().addDataSourceListener(connectionListener);
            }
        }
        refreshSqlConnection();
        if (source != null && !source.isConnected()) {
            connect(source, null);
        }
    }

    @Nullable
    DBPDataSourceContainer selectedConnection() {
        return connection == null ? null : connection.getSelectedItem();
    }

    @Nullable
    @Override
    public DBCExecutionContext getExecutionContext() {
        var selected = observedConnection;
        return selected == null || !selected.isConnected() ? null : DBUtils.getDefaultContext(selected.getDataSource(), false);
    }

    void connect(@NotNull DBPDataSourceContainer source, @Nullable DBRProgressListener onFinish) {
        // Run may be clicked while the connection started by the selector is still opening.
        if (pendingConnection != null) {
            pendingConnection.add(onFinish);
            return;
        }
        String preference = onFinish == null
            ? SQLPreferenceConstants.EDITOR_CONNECT_ON_ACTIVATE
            : SQLPreferenceConstants.EDITOR_CONNECT_ON_EXECUTE;
        var service = DBWorkbench.getService(UIServiceConnections.class);
        if (service == null || !source.getPreferenceStore().getBoolean(preference)) {
            if (onFinish != null) {
                onFinish.onTaskFinished(Status.error(SQLEditorMessages.editors_sql_error_cant_obtain_session));
            }
            return;
        }
        var attempt = new ConnectionAttempt();
        attempt.add(onFinish);
        pendingConnection = attempt;
        service.connectDataSource(source, status -> UIUtils.asyncExec(() -> {
            if (connection.isDisposed() || pendingConnection != attempt) {
                return;
            }
            pendingConnection = null;
            refreshSqlConnection();
            attempt.finish(status);
            if (!status.isOK() && !status.matches(IStatus.CANCEL)) {
                DBWorkbench.getPlatformUI().showError(
                    SQLEditorMessages.sql_editor_connect_error_title,
                    NLS.bind(SQLEditorMessages.sql_editor_connect_error_message, source.getName()), status
                );
            }
        }));
    }

    private void refreshSqlConnection() {
        DataSourcePropertyTester.firePropertyChange(DataSourcePropertyTester.PROP_TRANSACTION_ACTIVE);
        DataSourcePropertyTester.firePropertyChange(DataSourcePropertyTester.PROP_TRANSACTIONAL);
        if (sqlEditor != null) {
            sqlEditor.refreshConnection();
        }
    }

    @NotNull
    @Override
    public List<NotebookCell> cells() {
        return document == null ? List.of() : document.cells();
    }

    @Override
    public boolean isSqlNotebook() {
        return document != null && document.isSqlNotebook();
    }

    @NotNull
    @Override
    public NotebookCell insert(@Nullable NotebookCell before, @NotNull NotebookCell.Kind kind) {
        var cell = document.insert(before, kind);
        setDirty(true);
        return cell;
    }

    @Override
    public boolean move(@NotNull NotebookCell cell, @Nullable NotebookCell before) {
        if (!document.move(cell, before)) {
            return false;
        }
        setDirty(document.isModified());
        return true;
    }

    @Override
    public boolean delete(@NotNull NotebookCell cell) {
        if (!MessageDialog.openQuestion(getSite().getShell(), NotebookMessages.deleteCell, NotebookMessages.confirmDelete)
            || !confirmResultChanges(cell) || !document.delete(cell)) {
            return false;
        }
        setDirty(document.isModified());
        return true;
    }

    @Override
    public void update(@NotNull NotebookCell cell, @NotNull String source) {
        if (!cell.source().equals(source)) {
            cell.setSource(source);
            setDirty(cell.isModified() || document.isModified());
        }
    }

    @NotNull
    @Override
    public Control createResult(@NotNull Composite parent, @NotNull NotebookCell cell, @NotNull IntConsumer heightChanged) {
        if (sqlEditor == null) {
            sqlEditor = new NotebookSqlEditor(this, content);
        }
        return sqlEditor.createCell(parent, cell, heightChanged);
    }

    @Override
    public void setFocus() {
        if (view == null) {
            openSource.setFocus();
        } else {
            view.setFocus();
        }
    }

    @NotNull
    private static IEditorInput inputFor(@NotNull Path path) {
        var file = ResourceUtils.convertPathToWorkspaceFile(org.eclipse.core.runtime.Path.fromOSString(path.toString()));
        if (file != null && file.getParent().exists()) {
            return new FileEditorInput(file);
        }
        return new FileStoreEditorInput(EFS.getLocalFileSystem().fromLocalFile(path.toFile()));
    }

    @Override
    public int promptToSaveOnClose() {
        if (!confirmAllResultChanges()) {
            return CANCEL;
        }
        if (!dirty) {
            return NO;
        }
        var preferences = observedConnection == null
            ? DBWorkbench.getPlatform().getPreferenceStore()
            : observedConnection.getPreferenceStore();
        Path path = EditorUtils.getPathFromInput(getEditorInput());
        return path != null && Files.isWritable(path) && preferences.getBoolean(SQLPreferenceConstants.AUTO_SAVE_ON_CLOSE)
            ? YES : DEFAULT;
    }

    @Override
    public void doSave(@Nullable IProgressMonitor monitor) {
        if (!dirty || monitor != null && monitor.isCanceled()) {
            return;
        }
        Path path = EditorUtils.getPathFromInput(getEditorInput());
        if (path == null || !Files.isWritable(path)) {
            doSaveAs();
        } else {
            try {
                saveNotebook(getEditorInput(), monitor == null ? new NullProgressMonitor() : monitor, false);
            } catch (CoreException e) {
                MessageDialog.openError(getSite().getShell(), NotebookMessages.error, e.getMessage());
            }
        }
        if (dirty && monitor != null) {
            monitor.setCanceled(true);
        }
    }

    private void saveNotebook(
        @NotNull IEditorInput input,
        @NotNull IProgressMonitor monitor,
        boolean saveAs
    ) throws CoreException {
        var provider = new TextFileDocumentProvider();
        provider.connect(input);
        try {
            var buffer = provider.getDocument(input);
            // The provider may share a dirty buffer with another editor. Never replace its edits on shutdown.
            var other = getSite().getPage().findEditor(input);
            if (buffer == null || provider.canSaveDocument(input) || !provider.isSynchronized(input)
                || (other != null && other != this && (saveAs || other.isDirty()))) {
                monitor.setCanceled(true);
                showSaveConflict(input);
                return;
            }
            if (!saveAs && !buffer.get().equals(savedSource)) {
                var dialog = new MessageDialog(
                    getSite().getShell(), NotebookMessages.error, null,
                    NLS.bind(SQLEditorMessages.update_conflict_message, input.getName()), MessageDialog.QUESTION, 1,
                    SQLEditorMessages.update_conflict_message_overwrite, IDialogConstants.CANCEL_LABEL
                );
                if (dialog.open() != 0) {
                    return;
                }
            }
            String source = document.serialize();
            buffer.set(source);
            provider.saveDocument(monitor, input, buffer, false);
            if (!monitor.isCanceled()) {
                saved(input, source);
            }
        } finally {
            provider.disconnect(input);
        }
    }

    @Override
    public void doRevertToSaved() {
        if (!confirmAllResultChanges() || !dirty) {
            return;
        }
        try {
            loadDocument(getEditorInput());
        } catch (PartInitException e) {
            MessageDialog.openError(getSite().getShell(), NotebookMessages.error, e.getMessage());
            return;
        }
        view.dispose();
        view = new JupyterNotebookWidget(content, this);
        content.layout(true, true);
        setDirty(false);
    }

    @Override
    public void doSaveAs() {
        if (!isSaveAsAllowed()) {
            return;
        }
        var dialog = new FileDialog(getSite().getShell(), SWT.SAVE);
        dialog.setText(NotebookMessages.saveCopy);
        dialog.setFilterExtensions(new String[] {"*.ipynb"});
        dialog.setOverwrite(true);
        String path = dialog.open();
        if (path != null) {
            saveAs(Path.of(path));
        }
    }

    void saveAs(@NotNull Path target) {
        try {
            var input = inputFor(target);
            boolean exists = Files.exists(target);
            if (isOpenInAnotherEditor(input, target, exists)) {
                showSaveConflict(input);
                return;
            }
            if (exists) {
                // The native file dialog already confirmed replacement.
                saveNotebook(input, new NullProgressMonitor(), true);
            } else {
                String source = document.serialize();
                if (input instanceof FileEditorInput workspaceInput) {
                    workspaceInput.getFile().create(new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), false, null);
                } else {
                    Files.writeString(target, source, StandardOpenOption.CREATE_NEW);
                }
                saved(input, source);
            }
        } catch (IOException | CoreException e) {
            MessageDialog.openError(getSite().getShell(), NotebookMessages.error, e.getMessage());
        }
    }

    private boolean isOpenInAnotherEditor(
        @NotNull IEditorInput input,
        @NotNull Path target,
        boolean exists
    ) throws CoreException, IOException {
        Path absolute = target.toAbsolutePath().normalize();
        for (var window : getSite().getWorkbenchWindow().getWorkbench().getWorkbenchWindows()) {
            for (var page : window.getPages()) {
                for (var reference : page.getEditorReferences()) {
                    if (reference.getEditor(false) == this) {
                        continue;
                    }
                    // A file store input can still be open after its path stops resolving.
                    var other = reference.getEditorInput();
                    if (input.equals(other)) {
                        return true;
                    }
                    Path path = EditorUtils.getPathFromInput(other);
                    if (path != null && (absolute.equals(path.toAbsolutePath().normalize())
                        || exists && Files.exists(path) && Files.isSameFile(target, path))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void showSaveConflict(@NotNull IEditorInput input) {
        getSite().getPage().activate(this);
        getEditorSite().getActionBars().getStatusLineManager().setErrorMessage(
            input.getName() + " — " + NotebookMessages.saveConflict
        );
    }

    private void saved(@NotNull IEditorInput input, @NotNull String source) {
        savedSource = source;
        document.markSaved();
        view.markSaved();
        if (!input.equals(getEditorInput())) {
            saveConnection(input, selectedConnection());
            setInputWithNotify(input);
            setPartName(input.getName());
        }
        setDirty(false);
    }

    private void setDirty(boolean value) {
        if (!value) {
            getEditorSite().getActionBars().getStatusLineManager().setErrorMessage(null);
        }
        if (value != dirty) {
            dirty = value;
            save.setEnabled(value);
            firePropertyChange(ISaveablePart2.PROP_DIRTY);
        }
    }

    @Override
    public boolean isDirty() {
        return dirty || !dirtyResults.isEmpty();
    }

    @Nullable
    @Override
    public ResultSetViewer getResultSetController() {
        return activeResult == null ? null : activeResult.getResultSetController();
    }

    boolean resultChanged(@NotNull NotebookCell cell, @NotNull ResultSetViewer viewer) {
        boolean changed = viewer.isDirty()
            ? dirtyResults.put(cell, viewer) == null
            : dirtyResults.remove(cell, viewer);
        if (changed) {
            firePropertyChange(ISaveablePart2.PROP_DIRTY);
        }
        return changed;
    }

    void resultDisposed(@NotNull NotebookCell cell, @NotNull ResultSetViewer viewer) {
        dirtyResults.remove(cell, viewer);
        if (getResultSetController() == viewer) {
            activeResult = null;
        }
    }

    private boolean confirmAllResultChanges() {
        // Saving or discarding a result removes it from the map.
        for (var cell : List.copyOf(dirtyResults.keySet())) {
            if (!confirmResultChanges(cell)) {
                return false;
            }
        }
        return true;
    }

    boolean confirmResultChanges(@NotNull NotebookCell cell) {
        var viewer = dirtyResults.get(cell);
        if (viewer == null) {
            return true;
        }
        if (viewer.getModel().isUpdateInProgress()) {
            return false;
        }
        view.showControl(viewer.getControl());
        int answer = viewer.promptToSaveOnClose();
        if (answer != YES) {
            return answer == NO;
        }
        // Wait for the database before replacing the result. File autosave must never write rows.
        try {
            return Boolean.TRUE.equals(UIUtils.runWithMonitor(monitor -> viewer.applyChanges(monitor, new ResultSetSaveSettings())))
                && !viewer.isDirty();
        } catch (DBException e) {
            MessageDialog.openError(getSite().getShell(), NotebookMessages.error, e.getMessage());
            return false;
        }
    }

    @Override
    public boolean isSaveAsAllowed() {
        return document != null;
    }
}
