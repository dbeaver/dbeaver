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

import org.eclipse.core.filesystem.EFS;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.ISaveablePart2;
import org.eclipse.ui.IWorkbenchCommandConstants;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.commands.ICommandService;
import org.eclipse.ui.editors.text.TextFileDocumentProvider;
import org.eclipse.ui.handlers.IHandlerService;
import org.eclipse.ui.ide.FileStoreEditorInput;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.editors.sql.SQLPreferenceConstants;

import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicBoolean;

/** Runs only in a disposable workbench. */
final class NotebookSaveTest {
    private NotebookSaveTest() {
    }

    static void check(@NotNull IWorkbenchPage page) throws Exception {
        var path = Files.createTempFile("notebook-save-", ".ipynb");
        var input = new FileStoreEditorInput(EFS.getLocalFileSystem().fromLocalFile(path.toFile()));
        var store = DBWorkbench.getPlatform().getPreferenceStore();
        String key = SQLPreferenceConstants.AUTO_SAVE_ON_CLOSE;
        boolean initial = store.getBoolean(key);
        try {
            Files.writeString(path, """
                {"nbformat":4,"nbformat_minor":5,"metadata":{"extra":42},"cells":[
                  {"cell_type":"markdown","metadata":{},"source":"First"}
                ]}
                """);
            var editor = (NotebookEditor) page.openEditor(input, NotebookEditor.ID);
            assert !editor.isDirty();
            editor.update(editor.cells().getFirst(), "First edit");
            var monitor = new NullProgressMonitor();
            editor.doSave(monitor);
            assert !monitor.isCanceled() && !editor.isDirty();
            assert editor.getEditorInput() == input;
            assert Files.readString(path).contains("First edit");

            editor.update(editor.cells().getFirst(), "Сохранено");
            var window = page.getWorkbenchWindow();
            var handlers = window.getService(IHandlerService.class);
            var saveAs = window.getService(ICommandService.class).getCommand(IWorkbenchCommandConstants.FILE_SAVE_AS);
            saveAs.setEnabled(handlers.getCurrentState());
            assert page.getActiveEditor() == editor && saveAs.isEnabled();
            handlers.executeCommand(IWorkbenchCommandConstants.FILE_SAVE, null);
            assert !editor.isDirty();
            assert editor.getEditorInput() == input;
            String saved = Files.readString(path);
            assert saved.contains("Сохранено") && saved.contains("extra");

            store.setValue(key, false);
            editor.update(editor.cells().getFirst(), "Discard");
            assert editor.promptToSaveOnClose() == ISaveablePart2.DEFAULT;
            cancelDialog(page.getWorkbenchWindow().getShell().getDisplay());
            assert !page.closeEditor(editor, true);
            assert editor.isDirty() && Files.readString(path).equals(saved);
            editor.doRevertToSaved();
            assert !editor.isDirty() && editor.cells().getFirst().source().equals("Сохранено");

            store.setValue(key, true);
            checkSharedBuffer(page, editor, input, saved);
            editor.update(editor.cells().getFirst(), "Saved on close");
            assert editor.promptToSaveOnClose() == ISaveablePart2.YES;
            assert page.closeEditor(editor, true);
            assert Files.readString(path).contains("Saved on close");

            editor = (NotebookEditor) page.openEditor(input, NotebookEditor.ID);
            editor.update(editor.cells().getFirst(), "Local");
            Files.writeString(path, saved);
            cancelDialog(page.getWorkbenchWindow().getShell().getDisplay());
            editor.doSave(monitor);
            assert monitor.isCanceled() && editor.isDirty();
            assert Files.readString(path).equals(saved);
            assert editor.cells().getFirst().source().equals("Local");
            checkOpenTarget(page, editor);
            checkSaveAs(editor);
            assert Files.readString(path).equals(saved);
            assert page.closeEditor(editor, false);
        } finally {
            store.setValue(key, initial);
            Files.deleteIfExists(path);
        }
    }

    private static void checkSharedBuffer(
        @NotNull IWorkbenchPage page,
        @NotNull NotebookEditor editor,
        @NotNull FileStoreEditorInput input,
        @NotNull String saved
    ) throws Exception {
        var provider = new TextFileDocumentProvider();
        provider.connect(input);
        try {
            var buffer = provider.getDocument(input);
            buffer.set("Unsaved text");
            editor.update(editor.cells().getFirst(), "Notebook edit");
            assert editor.promptToSaveOnClose() == ISaveablePart2.YES;
            assert !page.closeEditor(editor, true);
            assert editor.isDirty() && editor.cells().getFirst().source().equals("Notebook edit");
            assert buffer.get().equals("Unsaved text");
            assert Files.readString(java.nio.file.Path.of(input.getURI())).equals(saved);
        } finally {
            provider.disconnect(input);
        }
    }

    private static void checkOpenTarget(@NotNull IWorkbenchPage page, @NotNull NotebookEditor editor) throws Exception {
        var target = Files.createTempFile("notebook-open-", ".ipynb");
        var alias = target.resolveSibling("alias-" + target.getFileName());
        var original = editor.getEditorInput();
        try {
            Files.writeString(target, NotebookDocumentTest.SQL_NOTEBOOK);
            var input = new FileStoreEditorInput(EFS.getLocalFileSystem().fromLocalFile(target.toFile()));
            var other = (NotebookEditor) page.openEditor(input, NotebookEditor.ID);
            try {
                other.update(other.cells().getFirst(), "Unsaved");
                page.activate(editor);
                // Creating symbolic links on Windows can require administrator privileges.
                if (!"win32".equals(SWT.getPlatform())) {
                    Files.createSymbolicLink(alias, target);
                    editor.saveAs(alias);
                    assert editor.isDirty() && editor.getEditorInput() == original;
                    assert Files.readString(target).equals(NotebookDocumentTest.SQL_NOTEBOOK);
                }
                Files.delete(target);
                editor.saveAs(target);
                assert editor.isDirty() && editor.getEditorInput() == original;
                assert Files.notExists(target);
                assert other.isDirty() && other.cells().getFirst().source().equals("Unsaved");
            } finally {
                page.closeEditor(other, false);
            }
        } finally {
            Files.deleteIfExists(alias);
            Files.deleteIfExists(target);
        }
    }

    private static void checkSaveAs(@NotNull NotebookEditor editor) throws Exception {
        var target = Files.createTempFile("notebook-replace-", ".ipynb");
        var copy = target.resolveSibling("copy-" + target.getFileName());
        try {
            Files.writeString(target, "Old content");
            var input = new FileStoreEditorInput(EFS.getLocalFileSystem().fromLocalFile(target.toFile()));
            var provider = new TextFileDocumentProvider();
            provider.connect(input);
            try {
                var original = editor.getEditorInput();
                provider.getDocument(input).set("Conflicting edit");
                editor.saveAs(target);
                assert editor.isDirty() && editor.getEditorInput() == original;
                assert Files.readString(target).equals("Old content");
                assert provider.getDocument(input).get().equals("Conflicting edit");
            } finally {
                provider.disconnect(input);
            }

            editor.saveAs(target);
            assert !editor.isDirty() && input.equals(editor.getEditorInput());
            assert Files.readString(target).contains("Local");
            editor.update(editor.cells().getFirst(), "Updated target");
            editor.doSave(new NullProgressMonitor());
            assert Files.readString(target).contains("Updated target");
            editor.update(editor.cells().getFirst(), "New copy");
            editor.saveAs(copy);
            assert !editor.isDirty() && Files.readString(copy).contains("New copy");
            assert Files.readString(target).contains("Updated target");
        } finally {
            Files.deleteIfExists(target);
            Files.deleteIfExists(copy);
        }
    }

    static void checkShutdown(@NotNull IWorkbenchPage page) throws Exception {
        var first = Files.createTempFile("notebook-exit-a-", ".ipynb");
        var second = Files.createTempFile("notebook-exit-b-", ".ipynb");
        try {
            for (var path : java.util.List.of(first, second)) {
                Files.writeString(path, """
                    {"nbformat":4,"nbformat_minor":5,"metadata":{},"cells":[]}
                    """);
                var input = new FileStoreEditorInput(EFS.getLocalFileSystem().fromLocalFile(path.toFile()));
                var editor = (NotebookEditor) page.openEditor(input, NotebookEditor.ID);
                editor.update(editor.insert(null, NotebookCell.Kind.MARKDOWN), path.getFileName().toString());
                assert editor.promptToSaveOnClose() == ISaveablePart2.YES;
            }
            boolean closed = page.getWorkbenchWindow().getWorkbench().close();
            assert closed;
            assert Files.readString(first).contains(first.getFileName().toString());
            assert Files.readString(second).contains(second.getFileName().toString());
        } finally {
            Files.deleteIfExists(first);
            Files.deleteIfExists(second);
        }
    }

    @NotNull
    static AtomicBoolean cancelDialog(@NotNull Display display) {
        var shown = new AtomicBoolean();
        display.addFilter(SWT.Show, new Listener() {
            @Override
            public void handleEvent(@NotNull Event event) {
                if (event.widget instanceof Shell dialog && dialog.getData() instanceof MessageDialog) {
                    shown.set(true);
                    display.removeFilter(SWT.Show, this);
                    display.asyncExec(dialog::close);
                }
            }
        });
        return shown;
    }
}
