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

import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.TextAttribute;
import org.eclipse.jface.text.source.ISourceViewer;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyleRange;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Event;
import org.eclipse.ui.PartInitException;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.jkiss.dbeaver.model.sql.parser.SQLRuleManager;
import org.jkiss.dbeaver.ui.UIStyles;
import org.jkiss.dbeaver.ui.editors.StringEditorInput;
import org.jkiss.dbeaver.ui.editors.SubEditorSite;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditorBase;
import org.jkiss.dbeaver.ui.editors.sql.syntax.SQLRuleScanner;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/** One scanner and at most one live SQL editor per notebook. */
final class NotebookSqlEditor {
    private final JupyterNotebookEditor host;
    private final List<NotebookSqlCell> cells = new ArrayList<>();
    private final SQLRuleScanner scanner = new SQLRuleScanner();
    private NotebookSqlAnalysis analysis;
    private volatile DBCExecutionContext context;
    private SQLEditorBase editor;
    private Composite editorPane;
    private NotebookSqlCell active;

    NotebookSqlEditor(@NotNull JupyterNotebookEditor host, @NotNull Composite owner) {
        this.host = host;
        context = host.getExecutionContext();
        reloadPreviewRules();
        NotebookTheme.onChange(owner, this::reloadPreviewRules);
        owner.addDisposeListener(event -> {
            analysis.dispose();
            scanner.dispose();
        });
    }

    @NotNull
    NotebookSqlCell createCell(@NotNull Composite parent, @NotNull NotebookCell cell, @NotNull IntConsumer heightChanged) {
        var control = new NotebookSqlCell(parent, host, cell, heightChanged);
        cells.add(control);
        control.addDisposeListener(event -> {
            analysis.detach(control.preview);
            cells.remove(control);
        });
        highlight(control.preview);
        control.onActivate(() -> activate(control));
        control.preview.addListener(SWT.MenuDetect, event -> {
            if (!event.doit) {
                return;
            }
            // The preview has no context menu. Open the live editor's menu on the first right click.
            event.doit = false;
            if (event.detail != SWT.MENU_KEYBOARD) {
                positionCaret(control.preview, event);
            }
            activate(control);
            var menu = editor.getTextViewer().getTextWidget().getMenu();
            if (menu != null && !menu.isDisposed()) {
                menu.setLocation(event.x, event.y);
                menu.setVisible(true);
            }
        });
        return control;
    }

    private static void positionCaret(@NotNull StyledText text, @NotNull Event event) {
        int offset = text.getOffsetAtPoint(text.toControl(event.x, event.y));
        var selection = text.getSelection();
        if (offset >= 0 && (offset < selection.x || offset >= selection.y)) {
            text.setSelection(offset);
        }
    }

    private void reloadPreviewRules() {
        if (analysis != null) {
            analysis.dispose();
        }
        var syntax = new SQLSyntaxManager();
        var source = context == null ? null : context.getDataSource();
        if (source == null) {
            syntax.init(syntax.getDialect(), syntax.getPreferenceStore());
        } else {
            syntax.init(source.getSQLDialect(), source.getContainer().getPreferenceStore());
        }
        var rules = new SQLRuleManager(syntax);
        rules.loadRules(source, false);
        scanner.refreshRules(source == null ? null : source.getContainer(), rules, null);
        analysis = new NotebookSqlAnalysis(context, syntax, scanner);
        for (var cell : cells) {
            highlight(cell.preview);
        }
    }

    private void highlight(@NotNull StyledText preview) {
        preview.setBackground(UIStyles.getDefaultTextBackground());
        preview.setForeground(UIStyles.getDefaultTextForeground());
        var document = new Document(preview.getText());
        scanner.setRange(document, 0, document.getLength());
        var styles = new ArrayList<StyleRange>();
        for (var token = scanner.nextToken(); !token.isEOF(); token = scanner.nextToken()) {
            if (token.getData() instanceof TextAttribute attr) {
                styles.add(new StyleRange(scanner.getTokenOffset(), scanner.getTokenLength(),
                    attr.getForeground(), attr.getBackground(), attr.getStyle()));
            }
        }
        preview.setStyleRanges(styles.toArray(StyleRange[]::new));
        analysis.attach(preview);
    }

    private void activate(@NotNull NotebookSqlCell next) {
        if (active == next) {
            return;
        }
        deactivate();
        refreshConnection();
        // Use a fresh editor input so undo cannot restore text from a different cell.
        var input = new StringEditorInput(next.cell.id() + ".sql", next.cell.source(), false, StandardCharsets.UTF_8.name());
        if (editorPane != null && editorPane.getParent() != next.query && !editorPane.setParent(next.query)) {
            // Some SWT backends cannot reparent native controls.
            editorPane.dispose();
        }
        if (editor == null) {
            createEditor(next.query, input);
        } else {
            editor.setInput(input);
        }
        editor.reloadSyntaxRules();
        active = next;
        var text = editor.getTextViewer().getTextWidget();
        host.notebook().beginEdit(next.cell, original -> {
            host.update(next.cell, original);
            deactivate();
        });
        next.show(editorPane);
        next.resizeQuery(text);
        // Focus listeners can reposition the caret while the embedded viewer is being activated.
        text.setFocus();
        copySelection(next.preview, text);
    }

    private void deactivate() {
        if (active == null) {
            return;
        }
        var previous = active;
        active = null;
        host.notebook().endEdit(previous.cell);
        final var text = editor.getTextViewer().getTextWidget();
        var preview = previous.preview;
        if (!preview.getText().equals(previous.cell.source())) {
            analysis.detach(preview);
            preview.setText(previous.cell.source());
            highlight(preview);
        }
        previous.show(preview);
        previous.resizeQuery(preview);
        copySelection(text, preview);
    }

    private static void copySelection(@NotNull StyledText source, @NotNull StyledText target) {
        target.setSelection(source.getSelection());
        target.setTopPixel(source.getTopPixel());
        target.setHorizontalPixel(source.getHorizontalPixel());
    }

    private void createEditor(@NotNull Composite parent, @NotNull StringEditorInput input) {
        editorPane = new Composite(parent, SWT.NONE);
        editorPane.setLayout(new FillLayout());
        editor = new SQLEditorBase() {
            {
                setHasVerticalRuler(false);
            }

            @Nullable
            @Override
            public DBCExecutionContext getExecutionContext() {
                return context;
            }

            @Override
            public boolean isFoldingEnabled() {
                return false;
            }
        };
        editorPane.addDisposeListener(event -> {
            editor.dispose();
            editor = null;
            editorPane = null;
            active = null;
        });
        try {
            editor.init(new SubEditorSite(host.getSite()), input);
        } catch (PartInitException e) {
            editorPane.dispose();
            throw new IllegalStateException("Cannot initialize the notebook SQL editor", e);
        }
        editor.createPartControl(editorPane);
        var viewer = editor.getTextViewer();
        StyledText text = viewer.getTextWidget();
        text.addListener(SWT.FocusIn, event -> refreshConnection());
        text.addVerifyKeyListener(event -> {
            if (event.keyCode == SWT.SPACE && (event.stateMask == SWT.CTRL || event.stateMask == SWT.MOD1)) {
                event.doit = false;
                viewer.doOperation(ISourceViewer.CONTENTASSIST_PROPOSALS);
            }
        });
        // Let completion proposals and linked editing handle the key first.
        viewer.appendVerifyKeyListener(event -> {
            if (!event.doit || active == null) {
                return;
            }
            if (event.stateMask == SWT.MOD1 && (event.keyCode == SWT.CR || event.keyCode == SWT.KEYPAD_CR)) {
                event.doit = false;
                active.results.runSQL();
            } else if (event.keyCode == SWT.ESC && event.stateMask == 0) {
                event.doit = false;
                host.notebook().cancelEdit(active.cell);
            }
        });
        text.addListener(SWT.MouseVerticalWheel, event -> {
            if (active != null) {
                active.scroll(text, event);
            }
        });
        viewer.addTextListener(event -> {
            if (active != null && event.getDocumentEvent() != null) {
                host.update(active.cell, viewer.getDocument().get());
                active.resizeQuery(text);
            }
        });
    }

    void refreshConnection() {
        var selected = host.getExecutionContext();
        if (selected != context) {
            context = selected;
            reloadPreviewRules();
            if (editor != null) {
                editor.reloadSyntaxRules();
                editor.getTextViewer().invalidateTextPresentation();
            }
        }
    }
}
