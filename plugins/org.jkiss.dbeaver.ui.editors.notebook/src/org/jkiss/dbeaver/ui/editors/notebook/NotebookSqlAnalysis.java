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

import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.ISchedulingRule;
import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.TextAttribute;
import org.eclipse.jface.text.TextPresentation;
import org.eclipse.swt.custom.StyleRange;
import org.eclipse.swt.custom.StyledText;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLModelPreferences;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.jkiss.dbeaver.model.sql.parser.SQLParserContext;
import org.jkiss.dbeaver.model.sql.parser.SQLRuleManager;
import org.jkiss.dbeaver.model.sql.parser.SQLScriptParser;
import org.jkiss.dbeaver.model.sql.parser.tokens.SQLTokenType;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.text.parser.TPTokenDefault;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.editors.sql.syntax.SQLRuleScanner;
import org.jkiss.dbeaver.ui.editors.sql.syntax.SQLTokenAdapter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/** Share analysis between identical previews. Only immutable SQL and symbol ranges cross threads. */
final class NotebookSqlAnalysis extends AbstractJob {
    private static final Log log = Log.getLog(NotebookSqlAnalysis.class);

    // Workbench tabs can open together and use the same JDBC metadata session.
    private record MetadataRule(@NotNull DBCExecutionContext context) implements ISchedulingRule {
        @Override
        public boolean contains(@NotNull ISchedulingRule rule) {
            return equals(rule);
        }

        @Override
        public boolean isConflicting(@NotNull ISchedulingRule rule) {
            return equals(rule);
        }
    }

    private record Symbol(int start, int length, @NotNull SQLTokenType type) {
    }

    private static final class Query {
        final List<StyledText> previews = new ArrayList<>();
        List<Symbol> symbols = List.of();
    }

    private final Map<String, Query> queries = new HashMap<>();
    private final ConcurrentLinkedQueue<String> pending = new ConcurrentLinkedQueue<>();
    private final DBCExecutionContext context;
    private final SQLSyntaxManager syntax;
    private final SQLRuleScanner scanner;

    NotebookSqlAnalysis(@Nullable DBCExecutionContext context, @NotNull SQLSyntaxManager syntax, @NotNull SQLRuleScanner scanner) {
        super("Notebook SQL");
        setSystem(true);
        if (context != null) {
            setRule(new MetadataRule(context));
        }
        this.context = context;
        this.syntax = syntax;
        this.scanner = scanner;
    }

    void attach(@NotNull StyledText preview) {
        if (!syntax.getPreferenceStore().getBoolean(SQLModelPreferences.ADVANCED_HIGHLIGHTING_ENABLE)) {
            return;
        }
        String sql = preview.getText();
        if (sql.isBlank()) {
            return;
        }
        var query = queries.get(sql);
        if (query == null) {
            query = new Query();
            queries.put(sql, query);
            pending.add(sql);
            schedule();
        }
        query.previews.add(preview);
        apply(preview, query.symbols);
    }

    void detach(@NotNull StyledText preview) {
        String sql = preview.getText();
        var query = queries.get(sql);
        if (query != null && query.previews.remove(preview) && query.previews.isEmpty()) {
            queries.remove(sql);
            pending.remove(sql);
        }
    }

    void dispose() {
        queries.clear();
        pending.clear();
        cancel();
    }

    @NotNull
    @Override
    protected IStatus run(@NotNull DBRProgressMonitor monitor) {
        var preferences = syntax.getPreferenceStore();
        boolean metadata = preferences.getBoolean(SQLModelPreferences.READ_METADATA_FOR_SEMANTIC_ANALYSIS)
            && !preferences.getBoolean(ModelPreferences.META_DISABLE_EXTRA_READ);
        var recognition = new SQLQueryRecognitionContext(
            monitor, context, metadata, metadata && preferences.getBoolean(SQLModelPreferences.VALIDATE_FUNCTIONS),
            syntax, syntax.getDialect()
        );
        while (!monitor.isCanceled()) {
            String sql = pending.poll();
            if (sql == null) {
                return Status.OK_STATUS;
            }
            try {
                var symbols = analyze(recognition, sql);
                UIUtils.asyncExec(() -> {
                    var query = queries.get(sql);
                    if (query != null) {
                        query.symbols = symbols;
                        for (var preview : query.previews) {
                            apply(preview, symbols);
                        }
                    }
                });
            } catch (RuntimeException e) {
                // Incomplete SQL keeps its lexical highlighting.
                log.debug("Could not analyze notebook SQL", e);
            }
        }
        return Status.CANCEL_STATUS;
    }

    @NotNull
    private List<Symbol> analyze(@NotNull SQLQueryRecognitionContext recognition, @NotNull String sql) {
        var source = context == null ? null : context.getDataSource();
        var rules = new SQLRuleManager(syntax);
        rules.loadRules(source, false);
        var parser = new SQLParserContext(source, syntax, rules, new Document(sql));
        var symbols = new ArrayList<Symbol>();
        for (var statement : SQLScriptParser.extractScriptQueries(parser, 0, sql.length(), false, false, false, true)) {
            if (recognition.getMonitor().isCanceled()) {
                break;
            }
            if (!(statement instanceof SQLQuery)) {
                continue;
            }
            recognition.reset();
            var model = SQLQueryModelRecognizer.recognizeQuery(recognition, statement.getOriginalText());
            if (model != null) {
                for (var entry : model.getAllSymbols()) {
                    var interval = entry.getInterval();
                    int start = statement.getOffset() + interval.a;
                    if (interval.a >= 0 && interval.length() > 0 && start + interval.length() <= sql.length()) {
                        symbols.add(new Symbol(start, interval.length(), entry.getSymbolClass().getTokenType()));
                    }
                }
            }
        }
        return List.copyOf(symbols);
    }

    private void apply(@NotNull StyledText preview, @NotNull List<Symbol> symbols) {
        if (symbols.isEmpty() || preview.isDisposed()) {
            return;
        }
        var presentation = new TextPresentation();
        for (var range : preview.getStyleRanges()) {
            presentation.addStyleRange(range);
        }
        for (var symbol : symbols) {
            var token = new SQLTokenAdapter(new TPTokenDefault(symbol.type()), scanner);
            if (token.getData() instanceof TextAttribute attr) {
                presentation.replaceStyleRange(new StyleRange(
                    symbol.start(), symbol.length(), attr.getForeground(), attr.getBackground(), attr.getStyle()
                ));
            }
        }
        TextPresentation.applyTextPresentation(presentation, preview);
    }
}
