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

import org.eclipse.jface.dialogs.MessageDialogWithToggle;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.ui.IStartup;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.commands.ICommandService;
import org.eclipse.ui.handlers.IHandlerService;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBeaverPreferences;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPConnectionType;
import org.jkiss.dbeaver.model.data.DBDAttributeBinding;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.RowDataReceiver;
import org.jkiss.dbeaver.registry.confirmation.ConfirmationConstants;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.actions.datasource.DataSourceHandler;
import org.jkiss.dbeaver.ui.config.sample.SampleDatabaseUtil;
import org.jkiss.dbeaver.ui.controls.SQLEditorThemeSettings;
import org.jkiss.dbeaver.ui.controls.SelectDataSourceCombo;
import org.jkiss.dbeaver.ui.controls.resultset.internal.ResultSetMessages;
import org.jkiss.dbeaver.ui.editors.StringEditorInput;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Isolated workbench tests. Set notebook.checkSQL=true to exercise the SQLite driver. */
public final class NotebookSqlEditorTest implements IStartup {
    private static final String SCRATCH_ID = "notebook-scratch-sqlite";

    @Override
    public void earlyStartup() {
        var workbench = PlatformUI.getWorkbench();
        // Let the workbench finish opening its window.
        var display = workbench.getDisplay();
        display.asyncExec(() -> display.timerExec(1500, () -> {
            // Avoid an exit dialog in this disposable workspace without persisting a preference.
            DBWorkbench.getPlatform().getPreferenceStore().setDefault(
                ConfirmationConstants.CONFIRM_PREF_KEY_PREFIX + DBeaverPreferences.CONFIRM_EXIT, MessageDialogWithToggle.ALWAYS
            );
            var page = workbench.getWorkbenchWindows()[0].getActivePage();
            try {
                String source = NotebookDocumentTest.SQL_NOTEBOOK;
                boolean checkSQL = Boolean.getBoolean("notebook.checkSQL");
                if (checkSQL) {
                    var project = DBWorkbench.getPlatform().getWorkspace().getActiveProject();
                    SampleDatabaseUtil.createSampleDatabase(project.getDataSourceRegistry());
                    source = source.replace("## Sales", "Paragraph.\\n\\n".repeat(80) + "## Sales");
                }
                var input = new StringEditorInput("test.ipynb", source, true, StandardCharsets.UTF_8.name());
                var host = (NotebookEditor) page.openEditor(input, NotebookEditor.ID);
                try {
                    check(host);
                    if (checkSQL) {
                        checkExecution(host);
                    } else {
                        var result = descendants(host.getSite().getShell(), NotebookResult.class).getFirst();
                        descendants(result, Button.class).getFirst().notifyListeners(SWT.Selection, new Event());
                        assert result.getResultSetController() == null;
                        assert descendants(result, Label.class).getFirst().getText().equals(NotebookMessages.connection);
                    }
                    checkSwtInsertion(host);
                } finally {
                    page.closeEditor(host, false);
                }
                checkEmptyNotebook(page);
                NotebookSaveTest.check(page);
                NotebookSaveTest.checkShutdown(page);
                System.out.println("Notebook SQL editor checks passed");
            } catch (Exception e) {
                throw new AssertionError(e);
            } finally {
                if (!workbench.isClosing()) {
                    workbench.close();
                }
            }
        }));
    }

    private static void checkEmptyNotebook(@NotNull IWorkbenchPage page) throws Exception {
        var input = new StringEditorInput("empty.ipynb", """
            {"nbformat":4,"nbformat_minor":5,"metadata":{"language_info":{"name":"python"}},"cells":[]}
            """, true, StandardCharsets.UTF_8.name());
        var host = (NotebookEditor) page.openEditor(input, NotebookEditor.ID);
        try {
            var shell = host.getSite().getShell();
            var row = descendants(shell, ToolBar.class).stream()
                .filter(bar -> bar.getItemCount() == 3 && bar.getItem(0).getText().equals("+ SQL")).findFirst().orElseThrow();
            assert !host.isDirty() && row.getVisible();
            row.getItem(2).notifyListeners(SWT.Selection, new Event());
            assert host.isDirty() && host.cells().size() == 1;
            assert !row.getVisible();
            row.getParent().notifyListeners(SWT.MouseEnter, new Event());
            assert row.getVisible();
            var delete = descendants(row.getParent().getParent(), ToolBar.class).stream()
                .filter(bar -> bar.getItemCount() == 1 && NotebookMessages.deleteCell.equals(bar.getItem(0).getToolTipText()))
                .findFirst().orElseThrow().getItem(0);
            row.setVisible(false);
            answerDeletion(shell.getDisplay(), true);
            delete.notifyListeners(SWT.Selection, new Event());
            assert host.cells().isEmpty() && row.getVisible();
            row.getItem(2).notifyListeners(SWT.Selection, new Event());
            var code = host.cells().getFirst();
            assert !code.isSql() && !code.isMarkdown();
            var source = descendants(row.getParent().getParent(), StyledText.class).getFirst();
            source.setText("print(123)");
            assert code.source().equals("print(123)");
            row.getItem(2).notifyListeners(SWT.Selection, new Event());
            assert host.cells().size() == 2;
            var appended = host.cells().getLast();
            assert !appended.isSql() && !appended.isMarkdown();
            assert host.cells().getFirst().source().equals("print(123)");
        } finally {
            page.closeEditor(host, false);
        }
    }

    private static void check(@NotNull NotebookEditor host) {
        var cells = descendants(host.getSite().getShell(), NotebookSqlCell.class);
        assert cells.size() == 2;
        var selector = descendants(host.getSite().getShell(), SelectDataSourceCombo.class).getFirst();
        assert java.util.Arrays.stream(selector.getParent().getChildren())
            .noneMatch(control -> control instanceof Button button && NotebookMessages.saveCopy.equals(button.getText()));
        for (var cell : cells) {
            assert cell.query.getChildren().length == 1 && cell.query.getChildren()[0] == cell.preview;
            assert cell.preview.getStyleRangeAtOffset(0).foreground != null;
        }
        var first = cells.getFirst();
        var second = cells.getLast();
        checkSemanticStyles(first.preview, second.preview);
        assert first.query.getChildren().length == 1 && second.query.getChildren().length == 1;
        final String untouched = second.cell.source();
        var shell = host.getSite().getShell();
        shell.forceActive();
        waitUntil(shell.getDisplay(), () -> shell.getDisplay().getActiveShell() == shell && first.preview.getClientArea().width > 0);
        var editor = activate(first, 3, 3);
        assert editor.getCaretOffset() == 3 : "Caret " + editor.getCaretOffset() + ", preview " + first.preview.getSelection();
        assert !host.isDirty();
        var next = activate(second, 2, 2);
        assert editor.isDisposed() || next == editor;
        assert next.getText().equals(untouched);

        // Moving back over the previous cell with no button down must not extend the selection.
        first.preview.notifyListeners(SWT.MouseMove, pointerAt(first.preview, 8));
        assert first.preview.getSelectionCount() == 0 && first.preview.getCaretOffset() == 3;

        editor = activate(first, 2, 6);
        assert editor.getSelectionText().equals("LECT");
        editor.setText("SELECT 42");
        int oneLine = first.query.getSize().y;
        if ((editor.getScrollbarsMode() & SWT.SCROLLBAR_OVERLAY) != 0) {
            assert first.query.getClientArea().height < 2 * editor.getLineHeight() : "Reserved a blank line for the scrollbar";
        }
        editor.setText("SELECT 42\nFROM Track");
        assert first.query.getSize().y == oneLine + editor.getLineHeight() : "SQL cell should grow by one line";
        editor.setText("SELECT 42");
        assert first.query.getSize().y == oneLine;
        assert host.isDirty() && first.cell.source().equals("SELECT 42");
        next = activate(second, 0, 0);
        assert editor.isDisposed() || next == editor;
        assert next.getText().equals(untouched);
        assert first.preview.getText().equals("SELECT 42");
        assert first.query.getSize().y == oneLine : "Preview and editor height differ";
        assert first.preview.getStyleRangeAtOffset(0).foreground != null;
        var restored = activate(first, 0, 0);
        assert restored.getText().equals("SELECT 42");
        assert second.cell.source().equals(untouched);
    }

    private static void checkExecution(@NotNull NotebookEditor host) throws Exception {
        var registry = DBWorkbench.getPlatform().getWorkspace().getActiveProject().getDataSourceRegistry();
        var sample = registry.getDataSource("dbeaver-sample-database-sqlite-1");
        host.selectConnection(sample);
        var shell = host.getSite().getShell();
        waitUntil(shell.getDisplay(), sample::isConnected);
        var cells = descendants(shell, NotebookSqlCell.class);
        var last = cells.getLast();
        var scroll = (ScrolledComposite) last.getParent().getParent();
        var previous = descendants(cells.getFirst(), Button.class).getFirst();
        shell.forceActive();
        previous.setFocus();
        scroll.setOrigin(0, scroll.getContent().getSize().y);
        int origin = scroll.getOrigin().y;
        assert origin > 0;
        var actions = descendants(last.getParent(), ToolBar.class).stream()
            .filter(bar -> bar.getParent().getData() == host.cells().getLast() && bar.getItemCount() == 2
                && NotebookMessages.edit.equals(bar.getItem(0).getText())).findFirst().orElseThrow();
        actions.getParent().notifyListeners(SWT.MouseEnter, new Event());
        for (int i = 0; i < 2; i++) {
            int before = scroll.getOrigin().y;
            actions.getItem(0).notifyListeners(SWT.Selection, new Event());
            var bar = scroll.getVerticalBar();
            assert scroll.getOrigin().y == Math.min(before, bar.getMaximum() - bar.getThumb()) : "Markdown toggle moved the notebook";
        }
        previous.setFocus();
        scroll.setOrigin(0, origin);
        runCompact(last, "CREATE TEMP TABLE notebook_test (id INTEGER PRIMARY KEY)");
        assert scroll.getOrigin().y == origin : "Running SQL scrolled back to the previous cell";
        checkExecutionConfirmation(host, last);
        var insert = runCompact(last, "INSERT INTO temp.notebook_test VALUES (1), (2)");
        assert insert.contains(NotebookMessages.affectedRows + " 2") : insert;
        assert scroll.getOrigin().y == origin : "Replacing a grid moved the notebook";

        var result = descendants(last, NotebookResult.class).getFirst();
        try (var session = result.getExecutionContext().openSession(new VoidProgressMonitor(), DBCExecutionPurpose.USER, "Refresh")) {
            try {
                var receiver = new RowDataReceiver(new DBDAttributeBinding[0]);
                result.getDataContainer().readData(null, session, receiver, null, 0, 200, 0, 0);
                throw new AssertionError("An implicit refresh repeated the INSERT");
            } catch (DBCException expected) {
                assert NotebookMessages.rerun.equals(expected.getMessage());
            }
        }
        var updated = run(last, "UPDATE temp.notebook_test SET id = 3 WHERE id = 2 RETURNING id");
        assert updated.intValue() == 3;
        var deleted = runCompact(last, "DELETE FROM temp.notebook_test WHERE id = 1");
        assert deleted.contains(NotebookMessages.affectedRows + " 1") : deleted;
        var count = run(last, "SELECT COUNT(*) FROM temp.notebook_test");
        assert count.intValue() == 1;
        var empty = runCompact(last, "SELECT 1 WHERE 0");
        assert empty.contains(ResultSetMessages.controls_resultset_viewer_status_no_data) : empty;
        var zero = runCompact(last, "DELETE FROM temp.notebook_test WHERE 0");
        assert zero.contains(NotebookMessages.affectedRows + " 0") : zero;
        checkDangerousStatements(host, last);
        var error = runCompact(last, "SELECT * FROM temp.notebook_test");
        assert error.contains("notebook_test") : error;
        // Register the second database only after opening and using the notebook.
        var config = new DBPConnectionConfiguration(sample.getConnectionConfiguration());
        config.setDatabaseName(":memory:");
        config.setUrl(sample.getDriver().getConnectionURL(config));
        var second = registry.createDataSource(SCRATCH_ID, sample.getDriver(), config);
        second.setName("Notebook test (SQLite)");
        registry.addDataSource(second);
        DataSourceHandler.connectToDataSource(null, second, null);
        waitUntil(shell.getDisplay(), second::isConnected);
        checkConnectionSwitch(host, last);
        assert run(last, "SELECT 42").intValue() == 42;
        checkResize(scroll, cells.getFirst(), last);
        checkSmartCommit(host, last);
    }

    private static void checkSmartCommit(@NotNull NotebookEditor host, @NotNull NotebookSqlCell cell) throws Exception {
        var store = host.selectedConnection().getPreferenceStore();
        String key = ModelPreferences.TRANSACTIONS_SMART_COMMIT;
        boolean configured = store.contains(key);
        boolean initial = store.getBoolean(key);
        var result = descendants(cell, NotebookResult.class).getFirst();
        var context = result.getExecutionContext();
        var manager = DBUtils.getTransactionManager(context);
        assert manager != null && manager.isAutoCommit();
        try (var session = context.openSession(new VoidProgressMonitor(), DBCExecutionPurpose.USER, "Smart commit")) {
            store.setValue(key, false);
            runCompact(cell, "CREATE TEMP TABLE smart_test (id INTEGER PRIMARY KEY)");
            runCompact(cell, "INSERT INTO smart_test VALUES (1)");
            assert manager.isAutoCommit();
            store.setValue(key, true);
            runCompact(cell, "INSERT INTO smart_test VALUES (1)");
            assert manager.isAutoCommit() : "Failed first write left a transaction open";
            runCompact(cell, "UPDATE smart_test SET id = 2 WHERE id = 1");
            assert !manager.isAutoCommit();
            assert run(cell, "SELECT id FROM smart_test").intValue() == 2;
            runCompact(cell, "INSERT INTO smart_test VALUES (2)");
            assert !manager.isAutoCommit() : "Failed write committed a pending transaction";
            var window = host.getSite().getWorkbenchWindow();
            var handlers = window.getService(IHandlerService.class);
            var commands = window.getService(ICommandService.class);
            for (String id : List.of("org.jkiss.dbeaver.core.commit", "org.jkiss.dbeaver.core.rollback")) {
                var command = commands.getCommand(id);
                command.setEnabled(handlers.getCurrentState());
                assert command.isEnabled() : id;
            }
            handlers.executeCommand("org.jkiss.dbeaver.core.rollback", null);
            assert run(cell, "SELECT id FROM smart_test").intValue() == 1;
            manager.setAutoCommit(session.getProgressMonitor(), true);
        } finally {
            if (configured) {
                store.setValue(key, initial);
            } else {
                store.setToDefault(key);
            }
        }
    }

    private static void checkExecutionConfirmation(@NotNull NotebookEditor host, @NotNull NotebookSqlCell cell) {
        var config = host.selectedConnection().getConnectionConfiguration();
        var original = config.getConnectionType();
        var guarded = new DBPConnectionType(original);
        guarded.setConfirmExecute(true);
        config.setConnectionType(guarded);
        try {
            cancelExecution(cell, "INSERT INTO temp.notebook_test VALUES (1)");
            assert run(cell, "SELECT COUNT(*) FROM temp.notebook_test").intValue() == 0;
        } finally {
            config.setConnectionType(original);
        }
    }

    private static void checkDangerousStatements(@NotNull NotebookEditor host, @NotNull NotebookSqlCell cell) {
        var config = host.selectedConnection().getConnectionConfiguration();
        var original = config.getConnectionType();
        var unguarded = new DBPConnectionType(original);
        unguarded.setConfirmExecute(false);
        var store = DBWorkbench.getPlatform().getPreferenceStore();
        String danger = ConfirmationConstants.CONFIRM_DANGER_SQL_KEY;
        String drop = ConfirmationConstants.CONFIRM_DROP_SQL_KEY;
        String previousDanger = store.isDefault(danger) ? null : store.getString(danger);
        String previousDrop = store.isDefault(drop) ? null : store.getString(drop);
        try {
            config.setConnectionType(unguarded);
            store.setValue(danger, MessageDialogWithToggle.PROMPT);
            store.setValue(drop, MessageDialogWithToggle.PROMPT);
            cancelExecution(cell, "UPDATE temp.notebook_test SET id = 42");
            cancelExecution(cell, "DELETE FROM temp.notebook_test");
            cancelExecution(cell, "DROP TABLE temp.notebook_test");
            assert run(cell, "SELECT id FROM temp.notebook_test").intValue() == 3;
            runCompact(cell, "UPDATE temp.notebook_test SET id = 4 WHERE id = 3");
            assert run(cell, "SELECT id FROM temp.notebook_test").intValue() == 4;

            store.setValue(danger, MessageDialogWithToggle.ALWAYS);
            runCompact(cell, "DELETE FROM temp.notebook_test");
            assert run(cell, "SELECT COUNT(*) FROM temp.notebook_test").intValue() == 0;
            store.setValue(drop, MessageDialogWithToggle.ALWAYS);
            runCompact(cell, "DROP TABLE temp.notebook_test");
        } finally {
            config.setConnectionType(original);
            if (previousDanger == null) {
                store.setToDefault(danger);
            } else {
                store.setValue(danger, previousDanger);
            }
            if (previousDrop == null) {
                store.setToDefault(drop);
            } else {
                store.setValue(drop, previousDrop);
            }
        }
    }

    private static void cancelExecution(@NotNull NotebookSqlCell cell, @NotNull String sql) {
        cell.cell.setSource(sql);
        var result = descendants(cell, NotebookResult.class).getFirst();
        var confirmation = NotebookSaveTest.cancelDialog(cell.getDisplay());
        descendants(result, Button.class).getFirst().notifyListeners(SWT.Selection, new Event());
        assert confirmation.get() : sql;
        assert result.getResultSetController() == null : sql;
    }

    private static void checkResize(@NotNull ScrolledComposite scroll, @NotNull NotebookSqlCell first, @NotNull NotebookSqlCell last) {
        var size = scroll.getSize();
        int width = last.getSize().x;
        scroll.setOrigin(0, last.getLocation().y - 80);
        var viewer = descendants(last, NotebookResult.class).getFirst().getResultSetController();
        for (int delta : new int[] {-80, 0}) {
            scroll.setSize(size.x + delta, size.y);
            waitUntil(scroll.getDisplay(), () -> last.getSize().x == width + delta && first.getSize().x == width + delta);
            assert scroll.getOrigin().y > 0 && last.getLocation().y - scroll.getOrigin().y < scroll.getClientArea().height;
            assert descendants(last, NotebookResult.class).getFirst().getResultSetController() == viewer;
        }
    }

    private static void checkConnectionSwitch(@NotNull NotebookEditor host, @NotNull NotebookSqlCell cell) {
        var registry = DBWorkbench.getPlatform().getWorkspace().getActiveProject().getDataSourceRegistry();
        final var sample = registry.getDataSource("dbeaver-sample-database-sqlite-1");
        var second = registry.getDataSource(SCRATCH_ID);
        var selector = descendants(host.getSite().getShell(), SelectDataSourceCombo.class).getFirst();
        final var result = descendants(cell, NotebookResult.class).getFirst();
        final String sql = "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'Track'";
        host.selectConnection(second);
        assert selector.getSelectedItem() == second : "New connection lost by notebook selector";
        assert host.getExecutionContext().getDataSource().getContainer() == second;
        assert run(cell, sql).intValue() == 0;
        assert result.getExecutionContext().getDataSource().getContainer() == second;
        host.selectConnection(sample);
        assert selector.getSelectedItem() == sample;
        assert result.getExecutionContext().getDataSource().getContainer() == second : "Switch must not replay the query";
        assert host.getExecutionContext().getDataSource().getContainer() == sample;
        assert run(cell, sql).intValue() == 1;
        assert result.getExecutionContext().getDataSource().getContainer() == sample;
    }

    @NotNull
    private static NotebookResult execute(@NotNull NotebookSqlCell cell, @NotNull String sql) {
        cell.cell.setSource(sql);
        var result = descendants(cell, NotebookResult.class).getFirst();
        var previous = result.getResultSetController();
        var run = descendants(result, Button.class).stream()
            .filter(b -> b.getText().equals(NotebookMessages.run)).findFirst().orElseThrow();
        run.notifyListeners(SWT.Selection, new Event());
        var viewer = result.getResultSetController();
        assert viewer != null && viewer != previous : sql;
        assert !viewer.getControl().getVisible() : "Grid shown before data arrived";
        return result;
    }

    @NotNull
    private static String runCompact(@NotNull NotebookSqlCell cell, @NotNull String sql) {
        var result = execute(cell, sql);
        waitUntil(cell.getDisplay(), () -> result.getResultSetController() == null);
        assert result.getChildren().length == 2 : "Unexpected grid or resize grip";
        waitUntil(cell.getDisplay(), () -> result.getSize().y == result.computeSize(SWT.DEFAULT, SWT.DEFAULT).y);
        var text = descendants(result, Label.class).getFirst().getText();
        assert !text.isBlank() && !text.endsWith("…") : sql;
        return text;
    }

    @NotNull
    private static Number run(@NotNull NotebookSqlCell cell, @NotNull String sql) {
        var result = execute(cell, sql);
        var viewer = result.getResultSetController();
        waitUntil(cell.getDisplay(), () -> viewer.getControl().isDisposed()
            || !viewer.isRefreshInProgress() && viewer.getControl().getVisible());
        assert !viewer.getControl().isDisposed() : sql + " — " + descendants(result, Label.class).getFirst().getText();
        assert viewer.getModel().getRowCount() == 1;
        return (Number) viewer.getModel().getRow(0).getValues()[0];
    }

    private static void checkSwtInsertion(@NotNull NotebookEditor host) {
        var shell = host.getSite().getShell();
        var cells = descendants(shell, NotebookSqlCell.class);
        var body = cells.getFirst().getParent();
        var result = descendants(cells.getLast(), NotebookResult.class).getFirst();
        final var viewer = result.getResultSetController();
        var rows = descendants(body, ToolBar.class).stream()
            .filter(bar -> bar.getParent().getParent() == body && bar.getItemCount() >= 2 && bar.getItem(0).getText().equals("+ SQL"))
            .toList();
        assert rows.size() == host.cells().size() + 1;
        var middle = rows.get(2);
        final var following = host.cells().get(2);
        middle.getParent().notifyListeners(SWT.MouseEnter, new Event());
        assert middle.getVisible();
        middle.getItem(1).notifyListeners(SWT.Selection, new Event());
        assert host.cells().get(2).isMarkdown() && host.cells().get(3) == following;
        var source = descendants(body, StyledText.class).stream()
            .filter(text -> text.getParent() == body && text.getEditable() && text.getVisible()).findFirst().orElseThrow();
        shell.forceActive();
        waitUntil(body.getDisplay(), () -> source.getSize().x > 0 && source.isFocusControl());
        var scroll = (ScrolledComposite) body.getParent();
        assert scroll.getClientArea().intersects(shell.getDisplay().map(body, scroll, source.getBounds()));
        assert source.getLocation().y > cells.getFirst().getLocation().y;
        assert source.getLocation().y < middle.getParent().getLocation().y;
        source.setText("## New section");
        assert host.cells().get(2).source().equals("## New section");
        var actions = descendants(body, ToolBar.class).stream()
            .filter(bar -> bar.getParent().getData() == host.cells().get(2) && bar.getItemCount() == 2
                && NotebookMessages.deleteCell.equals(bar.getItem(1).getToolTipText()))
            .findFirst().orElseThrow();
        actions.getParent().notifyListeners(SWT.MouseEnter, new Event());
        assert actions.getVisible() && source.getSize().x == actions.getParent().getSize().x;
        var toggle = actions.getItem(0);
        assert NotebookMessages.preview.equals(toggle.getText());
        toggle.notifyListeners(SWT.Selection, new Event());
        assert !source.getVisible() && NotebookMessages.edit.equals(toggle.getText());
        toggle.notifyListeners(SWT.Selection, new Event());
        assert source.getVisible() && source.getText().equals("## New section");
        shell.forceActive();
        rows.getLast().getItem(0).notifyListeners(SWT.Selection, new Event());
        var added = descendants(body, NotebookSqlCell.class).getLast();
        assert added.cell == host.cells().getLast() && added.cell.isSql();
        waitUntil(body.getDisplay(), () -> added.getSize().x > 0);
        assert added.getLocation().y < rows.getLast().getParent().getLocation().y;
        typeSql(added);
        assert scroll.getClientArea().intersects(shell.getDisplay().map(body, scroll, added.getBounds()));
        assert result.getResultSetController() == viewer && !result.isDisposed();
        if (viewer != null) {
            var value = run(added, added.cell.source());
            assert value.intValue() == 123;
        }
        var addedResult = descendants(added, NotebookResult.class).getFirst();
        final var addedViewer = addedResult.getResultSetController();
        var row = java.util.Arrays.stream(body.getChildren()).filter(c -> c.getData() == added.cell)
            .map(Composite.class::cast).findFirst().orElseThrow();
        var target = rows.get(rows.size() - 2).getParent();
        scroll.setOrigin(0, target.getLocation().y - 10);
        var controls = List.of(body.getChildren());
        var grip = (Canvas) controls.get(controls.indexOf(row) + 1);
        assert grip.getLocation().y == added.getLocation().y;
        assert grip.getLocation().x + grip.getSize().x <= added.getLocation().x;
        drag(grip, target, true);
        assert host.cells().getLast() == added.cell;
        drag(grip, target, false);
        assert host.cells().get(host.cells().size() - 2) == added.cell;
        assert !addedResult.isDisposed() && addedResult.getResultSetController() == addedViewer;
        waitUntil(body.getDisplay(), () -> added.getLocation().y < target.getLocation().y);
        final var delete = descendants(row, ToolBar.class).stream().filter(t -> t.getItemCount() == 1)
            .findFirst().orElseThrow().getItem(0);
        // A toolbar click can leave keyboard focus in a distant cell on macOS.
        descendants(cells.getFirst(), Button.class).getFirst().setFocus();
        scroll.setOrigin(0, row.getLocation().y - 10);
        int origin = scroll.getOrigin().y;
        assert viewer == null || origin > 0;
        answerDeletion(body.getDisplay(), false);
        delete.notifyListeners(SWT.Selection, new Event());
        assert !added.isDisposed() && host.cells().contains(added.cell);
        assert scroll.getOrigin().y == origin : "Cancelling deletion moved the notebook";
        grip.setFocus();
        scroll.setOrigin(0, origin);
        answerDeletion(body.getDisplay(), true);
        delete.notifyListeners(SWT.Selection, new Event());
        assert added.isDisposed() && !host.cells().contains(added.cell);
        var bar = scroll.getVerticalBar();
        int expected = Math.min(origin, bar.getMaximum() - bar.getThumb());
        assert scroll.getOrigin().y == expected : "Deleting a cell scrolled away from " + expected + " to " + scroll.getOrigin().y;
        assert !result.isDisposed() && result.getResultSetController() == viewer;
    }

    private static void drag(@NotNull Canvas grip, @NotNull Composite target, boolean cancel) {
        var mouse = new Event();
        mouse.button = 1;
        mouse.x = mouse.y = 10;
        grip.notifyListeners(SWT.MouseDown, mouse);
        var point = grip.toControl(target.toDisplay(12, 5));
        mouse.x = point.x;
        mouse.y = point.y;
        mouse.stateMask = SWT.BUTTON1;
        grip.notifyListeners(SWT.MouseMove, mouse);
        if (cancel) {
            var key = new Event();
            key.keyCode = SWT.ESC;
            grip.notifyListeners(SWT.KeyDown, key);
        }
        grip.notifyListeners(SWT.MouseUp, mouse);
    }

    private static void answerDeletion(@NotNull Display display, boolean confirm) {
        display.addFilter(SWT.Show, new Listener() {
            @Override
            public void handleEvent(@NotNull Event event) {
                if (event.widget instanceof Shell dialog && NotebookMessages.deleteCell.equals(dialog.getText())) {
                    display.removeFilter(SWT.Show, this);
                    display.asyncExec(() -> {
                        if (confirm) {
                            dialog.getDefaultButton().notifyListeners(SWT.Selection, new Event());
                        } else {
                            dialog.close();
                        }
                    });
                }
            }
        });
    }

    private static void typeSql(@NotNull NotebookSqlCell cell) {
        waitUntil(cell.getDisplay(), () -> descendants(cell.query, StyledText.class).stream().anyMatch(StyledText::getEditable));
        var editor = descendants(cell.query, StyledText.class).stream().filter(StyledText::getEditable).findFirst().orElseThrow();
        assert editor.getText().isEmpty();
        int oneLine = cell.query.getSize().y;
        editor.setText("SELECT 123");
        assert cell.query.getSize().y == oneLine;
        assert cell.cell.source().equals("SELECT 123");
        assert descendants(cell, NotebookResult.class).getFirst().getResultSetController() == null;
    }

    private static void checkSemanticStyles(@NotNull StyledText tracks, @NotNull StyledText sales) {
        int alias = sales.getText().indexOf("Invoices");
        waitUntil(sales.getDisplay(), () -> (sales.getStyleRangeAtOffset(alias).fontStyle & SWT.ITALIC) != 0);
        var colors = SQLEditorThemeSettings.instance;
        assert colors.editorColumnDerivedColor.equals(sales.getStyleRangeAtOffset(alias).foreground);
        int column = tracks.getText().indexOf("TrackId");
        int table = tracks.getText().indexOf("Track ORDER");
        assert colors.editorColumnColor.equals(tracks.getStyleRangeAtOffset(column).foreground);
        assert colors.editorTableColor.equals(tracks.getStyleRangeAtOffset(table).foreground);
    }

    private static void waitUntil(@NotNull Display display, @NotNull BooleanSupplier ready) {
        boolean[] timedOut = {false};
        Runnable timeout = () -> timedOut[0] = true;
        display.timerExec(10000, timeout);
        try {
            while (!timedOut[0] && !ready.getAsBoolean()) {
                if (!display.readAndDispatch()) {
                    display.sleep();
                }
            }
            assert !timedOut[0] : "Timed out waiting for the notebook UI";
        } finally {
            display.timerExec(-1, timeout);
        }
    }

    @NotNull
    private static StyledText activate(@NotNull NotebookSqlCell cell, int start, int end) {
        var preview = cell.preview;
        final int previewX = textStartX(cell, preview);
        var down = pointerAt(preview, start);
        down.button = 1;
        down.count = 1;
        preview.notifyListeners(SWT.MouseDown, down);

        // Run the queued focus callback before releasing the button, as during a real click.
        var display = preview.getDisplay();
        boolean[] dispatched = {false};
        display.asyncExec(() -> dispatched[0] = true);
        while (!dispatched[0]) {
            display.readAndDispatch();
        }
        assert preview.isVisible() : "Editor replaced the preview before MouseUp";
        if (start != end) {
            var drag = pointerAt(preview, end);
            drag.stateMask = SWT.BUTTON1;
            preview.notifyListeners(SWT.MouseMove, drag);
        }
        var up = pointerAt(preview, end);
        up.button = 1;
        up.stateMask = SWT.BUTTON1;
        preview.notifyListeners(SWT.MouseUp, up);
        var editor = descendants(cell.query, StyledText.class).stream().filter(StyledText::getEditable).findFirst().orElseThrow();
        waitUntil(display, () -> editor.getSize().x > 0);
        assert textStartX(cell, editor) == previewX : "SQL shifted on SWT activation";
        return editor;
    }

    private static int textStartX(@NotNull NotebookSqlCell cell, @NotNull StyledText text) {
        return cell.query.toControl(text.toDisplay(text.getLocationAtOffset(0))).x;
    }

    @NotNull
    private static Event pointerAt(@NotNull StyledText text, int offset) {
        var point = text.getLocationAtOffset(offset);
        var event = new Event();
        // Hit the leading half of the glyph, clear of rounding at the character boundary on HiDPI displays.
        event.x = point.x + 1;
        event.y = point.y + text.getLineHeight(offset) / 2;
        return event;
    }

    @NotNull
    private static <T> List<T> descendants(@NotNull Composite parent, @NotNull Class<T> type) {
        var result = new ArrayList<T>();
        for (var child : parent.getChildren()) {
            if (type.isInstance(child)) {
                result.add(type.cast(child));
            } else if (child instanceof Composite composite) {
                result.addAll(descendants(composite, type));
            }
        }
        return result;
    }
}
