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


import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.action.*;
import org.eclipse.jface.preference.IPreferenceStore;
import org.eclipse.jface.preference.PreferenceConverter;
import org.eclipse.jface.text.*;
import org.eclipse.jface.text.rules.FastPartitioner;
import org.eclipse.jface.text.source.*;
import org.eclipse.jface.text.source.projection.ProjectionAnnotationModel;
import org.eclipse.jface.text.source.projection.ProjectionSupport;
import org.eclipse.jface.text.source.projection.ProjectionViewer;
import org.eclipse.jface.util.IPropertyChangeListener;
import org.eclipse.jface.util.PropertyChangeEvent;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.jface.viewers.ISelectionProvider;
import org.eclipse.jface.viewers.StructuredSelection;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.events.ControlAdapter;
import org.eclipse.swt.events.ControlEvent;
import org.eclipse.swt.events.MouseAdapter;
import org.eclipse.swt.events.MouseEvent;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.IEditorInput;
import org.eclipse.ui.IWorkbenchCommandConstants;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.editors.text.EditorsUI;
import org.eclipse.ui.editors.text.IStorageDocumentProvider;
import org.eclipse.ui.internal.dialogs.PropertyDialog;
import org.eclipse.ui.texteditor.*;
import org.eclipse.ui.texteditor.spelling.SpellingAnnotation;
import org.eclipse.ui.texteditor.templates.ITemplatesPage;
import org.eclipse.ui.themes.IThemeManager;
import org.eclipse.ui.views.contentoutline.IContentOutlinePage;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.*;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceListener;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.*;
import org.jkiss.dbeaver.model.sql.completion.SQLCompletionContext;
import org.jkiss.dbeaver.model.sql.parser.*;
import org.jkiss.dbeaver.model.sql.semantics.SQLDocumentSyntaxContext;
import org.jkiss.dbeaver.model.sql.semantics.completion.SQLQueryCompletionContext;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.*;
import org.jkiss.dbeaver.ui.controls.resultset.ThemeConstants;
import org.jkiss.dbeaver.ui.editors.AbstractStorageEditorInput;
import org.jkiss.dbeaver.ui.editors.BaseTextEditorCommands;
import org.jkiss.dbeaver.ui.editors.EditorUtils;
import org.jkiss.dbeaver.ui.editors.StringEditorInput;
import org.jkiss.dbeaver.ui.editors.sql.internal.SQLEditorMessages;
import org.jkiss.dbeaver.ui.editors.sql.preferences.*;
import org.jkiss.dbeaver.ui.editors.sql.semantics.SQLBackgroundParsingJob;
import org.jkiss.dbeaver.ui.editors.sql.semantics.SQLEditorOutlinePage;
import org.jkiss.dbeaver.ui.editors.sql.semantics.SQLEditorSemanticMarkersManager;
import org.jkiss.dbeaver.ui.editors.sql.semantics.SQLSemanticErrorAnnotation;
import org.jkiss.dbeaver.ui.editors.sql.syntax.SQLCharacterPairMatcher;
import org.jkiss.dbeaver.ui.editors.sql.syntax.SQLEditorCompletionContext;
import org.jkiss.dbeaver.ui.editors.sql.syntax.SQLProblemAnnotation;
import org.jkiss.dbeaver.ui.editors.sql.syntax.SQLRuleScanner;
import org.jkiss.dbeaver.ui.editors.sql.templates.SQLTemplatesPage;
import org.jkiss.dbeaver.ui.editors.sql.util.SQLSymbolInserter;
import org.jkiss.dbeaver.ui.editors.text.BaseTextEditor;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.CommonUtils;
import org.jkiss.utils.Pair;

import java.io.File;
import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ResourceBundle;
import java.util.TreeMap;

/**
 * SQL Executor
 */
public abstract class SQLEditorBase extends BaseTextEditor implements
    DBPContextProvider,
    IErrorVisualizer,
    DBPPreferenceListener {

    static protected final Log log = Log.getLog(SQLEditorBase.class);
    public static final long MAX_FILE_LENGTH_FOR_RULES = 1024 * 1000 * 2; // 2MB
    private static final int SCROLL_ON_RESIZE_THRESHOLD_PX = 10;
    private static final String MATCHING_CHARACTER_COLOR = "writeOccurrenceIndicationColor";

    static final String STATS_CATEGORY_SELECTION_STATE = "SelectionState";

    static {
        // SQL editor preferences. Do this here because it initializes display
        // (that's why we can't run it in prefs initializer classes which run before workbench creation)
        {
            IPreferenceStore editorStore = EditorsUI.getPreferenceStore();
            editorStore.setDefault(SQLPreferenceConstants.MATCHING_BRACKETS, true);
            editorStore.setDefault(SQLPreferenceConstants.MATCHING_BRACKETS_HIGHLIGHT, true);
            //editorStore.setDefault(SQLPreferenceConstants.MATCHING_BRACKETS_COLOR, "128,128,128"); //$NON-NLS-1$

            // Enable "delete spaces as tabs" option by default
            // We use hardcoded constants instead of AbstractDecoratedTextEditorPreferenceConstants.EDITOR_DELETE_SPACES_AS_TABS
            // to allow compile on older Eclipse versions
            editorStore.setDefault("removeSpacesAsTabs", true);
        }
    }

    @NotNull
    private final SQLSyntaxManager syntaxManager;
    @NotNull
    private final SQLRuleScanner ruleScanner;
    @Nullable
    private SQLParserContext parserContext;
    private ProjectionSupport projectionSupport;
    private SQLBackgroundParsingJob backgroundParsingJob;
    private SQLEditorOutlinePage outlinePage;
    private SQLEditorSemanticMarkersManager semanticMarkersManager;

    //private Map<Annotation, Position> curAnnotations;

    //private IAnnotationAccess annotationAccess;
    private boolean hasVerticalRuler = true;
    private SQLTemplatesPage templatesPage;
    private IPropertyChangeListener themeListener;
    private final AbstractUIJob themeUpdateJob;
    private SQLEditorControl editorControl;

    private ICharacterPairMatcher characterPairMatcher;
    private SQLMatchingCharacterPainter matchingCharacterPainter;
    private SQLCompletionContext completionContext;
    private SQLOccurrencesHighlighter occurrencesHighlighter;
    private SQLSymbolInserter sqlSymbolInserter;

    private int lastQueryErrorPosition = -1;
    private volatile boolean bigDocument;
    private volatile boolean foldingAvailable = true;
    private volatile long bigDocumentTransitionGeneration;
    @Nullable
    private List<Object> partitionerSignature;
    private final SQLDocumentSizeTracker documentSizeTracker = new SQLDocumentSizeTracker(this::onBigDocumentChanged);

    public SQLEditorBase() {
        super();
        syntaxManager = new SQLSyntaxManager();
        ruleScanner = new SQLRuleScanner();
        themeUpdateJob = new AbstractUIJob("SQL editor theme update") {
            {
                setSystem(true);
            }

            @NotNull
            @Override
            protected IStatus runInUIThread(@NotNull DBRProgressMonitor monitor) {
                refreshSyntaxColors();
                return Status.OK_STATUS;
            }
        };
        themeListener = new IPropertyChangeListener() {
            @Override
            public void propertyChange(PropertyChangeEvent event) {
                if (event.getProperty().equals(IThemeManager.CHANGE_CURRENT_THEME) ||
                    event.getProperty().startsWith("org.jkiss.dbeaver.sql.editor")) {
                    switch (themeUpdateJob.getState()) {
                        case Job.WAITING, Job.SLEEPING -> themeUpdateJob.cancel();
                    }
                    themeUpdateJob.schedule(1000);
                }
            }
        };
        PlatformUI.getWorkbench().getThemeManager().addPropertyChangeListener(themeListener);

        //setDocumentProvider(new SQLDocumentProvider());
        setSourceViewerConfiguration(new SQLEditorSourceViewerConfiguration(this, getPreferenceStore()));
        setKeyBindingScopes(getKeyBindingContexts());  //$NON-NLS-1$

        completionContext = new SQLEditorCompletionContext(this);

        DBWorkbench.getPlatform().getPreferenceStore().addPropertyChangeListener(this);
    }

    private void refreshSyntaxColors() {
        ISourceViewer sourceViewer = getSourceViewer();
        if (sourceViewer != null && !sourceViewer.getTextWidget().isDisposed()) {
            refreshMatchingCharacterColor();
            // Reloading syntax rules also refreshes the presentation reconciler without
            // resetting undo history or the folding strategy cache.
            reloadSyntaxRules();
        }
    }

    private void refreshMatchingCharacterColor() {
        if (matchingCharacterPainter != null) {
            matchingCharacterPainter.setColor(getSharedColors().getColor(
                PreferenceConverter.getColor(getPreferenceStore(), MATCHING_CHARACTER_COLOR)));
            matchingCharacterPainter.paint(IPainter.CONFIGURATION);
        }
    }

    @Override
    public void gotoMarker(IMarker marker) {
        try {
            if (marker.getAttribute(SQLSemanticErrorAnnotation.MARKER_ATTRIBUTE_NAME) instanceof SQLSemanticErrorAnnotation annotation) {
                final IAnnotationModel annotationModel = this.getAnnotationModel();
                final TextViewer textViewer = this.getTextViewer();
                if (annotationModel != null && textViewer != null) {
                    Position position = annotationModel.getPosition(annotation);
                    if (!position.isDeleted) {
                        textViewer.setSelectedRange(position.getOffset(), position.getLength());
                        textViewer.revealRange(position.getOffset(), position.getLength());
                    }
                    return;
                }
            }
        } catch (CoreException e) {
            log.error("Error retrieving marker attribute", e);
        }

        super.gotoMarker(marker);
    }

    public SQLDocumentSyntaxContext getSyntaxContext() {
        return backgroundParsingJob == null ? null : backgroundParsingJob.getCurrentContext();
    }

    @Nullable
    public SQLQueryCompletionContext obtainCompletionContext(DBRProgressMonitor monitor, @NotNull Position completionRequestPosition) {
        return backgroundParsingJob == null ? null : backgroundParsingJob.obtainCompletionContext(monitor, completionRequestPosition);
    }

    @Override
    protected void setDocumentProvider(IEditorInput input) {
        if (input instanceof StringEditorInput) {
            if (!(getDocumentProvider() instanceof NonFileDocumentProvider)) {
                IDocumentProvider prov = new NonFileDocumentProvider(this, (StringEditorInput) input);
                setDocumentProvider(prov);
            }
        }
        super.setDocumentProvider(input);
    }

    @Override
    protected boolean isReadOnly() {
        IDocumentProvider provider = getDocumentProvider();
        return provider instanceof IDocumentProviderExtension &&
            ((IDocumentProviderExtension) provider).isReadOnly(getEditorInput());
    }

    public static boolean isBigScript(@Nullable IEditorInput editorInput) {
        return isBigScript(editorInput, getBigScriptFileLengthBoundary());
    }

    private static boolean isBigScript(@Nullable IEditorInput editorInput, long boundary) {
        if (editorInput != null) {
            File file = EditorUtils.getLocalFileFromInput(editorInput);
            return file != null && file.length() > boundary;
        }
        return false;
    }

    /**
     * Checks whether the editor document is large enough to disable expensive SQL editor services.
     * Unlike {@link #isBigScript(IEditorInput)}, this also covers SQL consoles and unsaved scripts
     * which have no associated file.
     * <p>
     * When a document is installed it is the only source of truth: the on-disk file size may be stale
     * (unsaved edits) and must not keep the editor in large-document mode after most of the content is
     * deleted. {@link #isBigScript(IEditorInput)} is used only while the editor has no document yet.
     */
    public boolean isBigDocument() {
        long boundary = getBigScriptFileLengthBoundary();
        IDocument document = getDocument();
        if (document == null) {
            // The editor is not initialized yet; the only available estimate is the on-disk size.
            return isBigScript(getEditorInput(), boundary);
        }
        Charset charset = documentSizeTracker.getAttachedCharset(document);
        if (charset == null) {
            charset = getDocumentCharset();
        }
        return documentSizeTracker.isBigDocument(document, charset, boundary);
    }

    @NotNull
    private Charset getDocumentCharset() {
        IEditorInput editorInput = getEditorInput();
        if (editorInput instanceof StringEditorInput stringInput) {
            try {
                return Charset.forName(stringInput.getStorage().getCharset());
            } catch (Exception e) {
                log.debug("Error detecting document charset", e);
            }
        } else {
            // Measure file-backed documents with the charset used to load/save them, not with the
            // platform default, so that the byte length matches the size the file will have.
            IFile file = EditorUtils.getFileFromInput(editorInput);
            if (file != null) {
                try {
                    return Charset.forName(file.getCharset());
                } catch (Exception e) {
                    log.debug("Error detecting file charset", e);
                }
            }
        }
        // External files have no IFile; use the encoding the installed document provider
        // loaded the document with before falling back to the default.
        if (getDocumentProvider() instanceof IStorageDocumentProvider storageProvider) {
            try {
                String encoding = storageProvider.getEncoding(editorInput);
                if (encoding != null) {
                    return Charset.forName(encoding);
                }
            } catch (Exception e) {
                log.debug("Error detecting document provider charset", e);
            }
        }
        return Charset.forName(GeneralUtils.getDefaultFileEncoding());
    }

    private void attachBigDocumentListener() {
        IDocument document = getDocument();
        documentSizeTracker.attach(document, document != null ? getDocumentCharset() : null);
        bigDocument = isBigDocument();
        foldingAvailable = isFoldingEnabled();
        if (getSourceViewerConfiguration() instanceof SQLEditorSourceViewerConfiguration configuration) {
            configuration.resetLargeDocumentState();
        }
        // A pending transition callback belongs to the previous document and must not reconfigure
        // services of the newly installed one.
        bigDocumentTransitionGeneration++;
    }

    private void detachBigDocumentListener() {
        documentSizeTracker.detach();
        bigDocumentTransitionGeneration++;
    }

    private void onBigDocumentChanged() {
        checkBigDocumentTransition();
        if ((bigDocument || !foldingAvailable)
            && getSourceViewerConfiguration() instanceof SQLEditorSourceViewerConfiguration configuration) {
            configuration.onLargeDocumentEdited();
        }
    }

    private void checkBigDocumentTransition() {
        boolean isBig = isBigDocument();
        if (isBig == bigDocument) {
            return;
        }
        bigDocument = isBig;
        final long transitionGeneration = ++bigDocumentTransitionGeneration;
        // Services which are configured eagerly (parser, syntax rules, auto-activation) must be re-applied
        // when the document crosses the large-document threshold. Defer this because reloading the syntax
        // rules must not run inside a document change notification.
        UIUtils.asyncExec(() -> {
            if (isDisposed() || getDocument() == null
                || transitionGeneration != bigDocumentTransitionGeneration
                || isBigDocument() != bigDocument) {
                // The editor is closing, the document was replaced or the document size crossed the
                // threshold again; only the callback of the latest transition must do the work.
                return;
            }
            if (occurrencesHighlighter != null) {
                occurrencesHighlighter.updateInput(getEditorInput());
            }
            applyLargeDocumentTransition();
            refreshAdvancedServices();
            if (this instanceof SQLEditor sqlEditor) {
                sqlEditor.refreshEditorIconAndTitle();
            }
            SQLEditorUtils.refreshSQLSyntaxParserCommandState();
        });
    }

    static long getBigScriptFileLengthBoundary() {
        return DBWorkbench.getPlatform().getPreferenceStore().getLong(SQLPreferenceConstants.SCRIPT_BIG_FILE_LENGTH_BOUNDARY);
    }

    static boolean isReadEmbeddedBinding() {
        return DBWorkbench.getPlatform().getPreferenceStore().getBoolean(SQLPreferenceConstants.SCRIPT_BIND_EMBEDDED_READ);
    }

    static boolean isConfirmReadEmbeddedBinding() {
        return DBWorkbench.getPlatform().getPreferenceStore().getBoolean(SQLPreferenceConstants.SCRIPT_BIND_EMBEDDED_READ_CONFIRM);
    }

    static boolean isWriteEmbeddedBinding() {
        return DBWorkbench.getPlatform().getPreferenceStore().getBoolean(SQLPreferenceConstants.SCRIPT_BIND_EMBEDDED_WRITE);
    }

    public boolean isAdvancedHighlightingEnabled() {
        return !isBigDocument()
            && this.getActivePreferenceStore().getBoolean(SQLModelPreferences.ADVANCED_HIGHLIGHTING_ENABLE);
    }

    private void handleInputChange(IEditorInput input) {
        occurrencesHighlighter.updateInput(input);
    }

    @Override
    protected void updateSelectionDependentActions() {
        super.updateSelectionDependentActions();
        updateStatusField(STATS_CATEGORY_SELECTION_STATE);
    }

    protected String[] getKeyBindingContexts() {
        return new String[] {
            TEXT_EDITOR_CONTEXT,
            SQLEditorContributions.SQL_EDITOR_CONTEXT,
            SQLEditorContributions.SQL_EDITOR_SCRIPT_CONTEXT
        };
    }

    @Override
    protected void initializeEditor() {
        super.initializeEditor();
        this.occurrencesHighlighter = new SQLOccurrencesHighlighter(this);
        setEditorContextMenuId(SQLEditorContributions.SQL_EDITOR_CONTEXT_MENU_ID);
        setRulerContextMenuId(SQLEditorContributions.SQL_RULER_CONTEXT_MENU_ID);
    }

    @Nullable
    public DBPDataSource getDataSource() {
        DBCExecutionContext context = getExecutionContext();
        return context == null ? null : context.getDataSource();
    }

    public DBPPreferenceStore getActivePreferenceStore() {
        if (this instanceof DBPDataSourceContainerProvider) {
            DBPDataSourceContainer container = ((DBPDataSourceContainerProvider) this).getDataSourceContainer();
            if (container != null) {
                return container.getPreferenceStore();
            }
        }
        DBPDataSource dataSource = getDataSource();
        return dataSource == null ? DBWorkbench.getPlatform().getPreferenceStore() : dataSource.getContainer().getPreferenceStore();
    }

    @Override
    protected void handlePreferenceStoreChanged(@NotNull PropertyChangeEvent event) {
        if (MATCHING_CHARACTER_COLOR.equals(event.getProperty())) {
            refreshMatchingCharacterColor();
        }
        if (!occurrencesHighlighter.handlePreferenceStoreChanged(event)) {
            super.handlePreferenceStoreChanged(event);
        }
    }

    @NotNull
    public SQLDialect getSQLDialect() {
        DBPDataSource dataSource = getDataSource();
        // Refresh syntax
        if (dataSource != null) {
            return dataSource.getSQLDialect();
        }
        return BasicSQLDialect.INSTANCE;
    }

    @NotNull
    public SQLSyntaxManager getSyntaxManager() {
        return syntaxManager;
    }

    @Nullable
    public SQLRuleManager getRuleManager() {
        if (parserContext == null) {
            return null;
        }
        return parserContext.getRuleManager();
    }

    @NotNull
    public SQLRuleScanner getRuleScanner() {
        return ruleScanner;
    }

    @Nullable
    public IAnnotationModel getAnnotationModel() {
        final ISourceViewer viewer = getSourceViewer();
        return viewer != null ? viewer.getAnnotationModel() : null;
    }

    @Nullable
    public ProjectionAnnotationModel getProjectionAnnotationModel() {
        final ProjectionViewer viewer = (ProjectionViewer) getSourceViewer();
        return viewer != null ? viewer.getProjectionAnnotationModel() : null;
    }

    public SQLEditorSourceViewerConfiguration getViewerConfiguration() {
        return (SQLEditorSourceViewerConfiguration) super.getSourceViewerConfiguration();
    }

    @Override
    public void createPartControl(@NotNull Composite parent) {
        setRangeIndicator(new DefaultRangeIndicator());

        editorControl = new SQLEditorControl(parent, this);
        super.createPartControl(editorControl);

        if (occurrencesHighlighter.isEnabled()) {
            occurrencesHighlighter.installOccurrencesFinder();
        }

        ProjectionViewer projectionViewer = (ProjectionViewer) getSourceViewer();
        projectionSupport = new ProjectionSupport(
            projectionViewer,
            getAnnotationAccess(),
            getSharedColors()
        );
        projectionSupport.addSummarizableAnnotationType("org.eclipse.ui.workbench.texteditor.error"); //$NON-NLS-1$
        projectionSupport.addSummarizableAnnotationType("org.eclipse.ui.workbench.texteditor.warning"); //$NON-NLS-1$
        projectionSupport.install();

        projectionViewer.doOperation(ProjectionViewer.TOGGLE);

        ISourceViewer sourceViewer = getSourceViewer();

        // Symbol inserter
        {
            sqlSymbolInserter = new SQLSymbolInserter(this);

            loadActivePreferenceSettings();

            if (sourceViewer instanceof ITextViewerExtension && sqlSymbolInserter != null) {
                ((ITextViewerExtension) sourceViewer).prependVerifyKeyListener(sqlSymbolInserter);
            }
        }

        if (sourceViewer != null) {
            final StyledText widget = sourceViewer.getTextWidget();

            // Mouse listener that moves cursor upon clicking with the right mouse button
            widget.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseUp(MouseEvent e) {
                    if (e.button != 3) {
                        return;
                    }

                    final StyledText widget = sourceViewer.getTextWidget();
                    final ISelectionProvider selectionProvider = sourceViewer.getSelectionProvider();
                    final ITextSelection selection = (ITextSelection) selectionProvider.getSelection();

                    int widgetOffset = widget.getOffsetAtPoint(new Point(e.x, e.y));

                    if (widgetOffset < 0) {
                        int lineIndex = widget.getLineIndex(e.y);
                        if (lineIndex + 1 >= widget.getLineCount()) {
                            widgetOffset = widget.getCharCount();
                        } else {
                            widgetOffset = widget.getOffsetAtLine(lineIndex + 1) - widget.getLineDelimiter().length();
                        }
                    }

                    if (widgetOffset < 0) {
                        return;
                    }

                    int modelOffset = sourceViewer instanceof ITextViewerExtension5 vext ? vext.widgetOffset2ModelOffset(widgetOffset)
                        : widgetOffset;

                    boolean withinExistingSelection = false;

                    if (selection instanceof IBlockTextSelection) {
                        for (IRegion region : ((IBlockTextSelection) selection).getRegions()) {
                            if (within(region, modelOffset)) {
                                withinExistingSelection = true;
                                break;
                            }
                        }
                    } else {
                        withinExistingSelection = within(new Region(selection.getOffset(), selection.getLength()), modelOffset);
                    }

                    if (!withinExistingSelection) {
                        selectionProvider.setSelection(new TextSelection(modelOffset, 0));
                    }
                }

                private boolean within(@NotNull IRegion region, int index) {
                    return region.getLength() > 0 && index >= region.getOffset() && index < region.getOffset() + region.getLength();
                }
            });

            // A listener that reveals obscured part of the document the cursor was located in before the control was resized
            widget.addControlListener(new ControlAdapter() {
                private int lastHeight;

                @Override
                public void controlResized(ControlEvent e) {
                    final int currentHeight = widget.getSize().y;
                    final int lastHeight = this.lastHeight;
                    this.lastHeight = currentHeight;

                    if (Math.abs(currentHeight - lastHeight) < SCROLL_ON_RESIZE_THRESHOLD_PX) {
                        return;
                    }

                    try {
                        final IDocument document = sourceViewer.getDocument();
                        final int visibleLine = sourceViewer.getBottomIndex();
                        final int currentLine = document.getLineOfOffset(sourceViewer.getSelectedRange().x);

                        if (currentLine > visibleLine) {
                            final int revealToLine = Math.min(document.getNumberOfLines() - 1, currentLine + 1);
                            final int revealToOffset = document.getLineOffset(revealToLine);
                            sourceViewer.revealRange(revealToOffset, 0);
                        }
                    } catch (BadLocationException ignored) {
                    }
                }
            });
        }

        updateVerticalRulerColors();
    }

    protected void loadActivePreferenceSettings() {
        if (sqlSymbolInserter == null) {
            return;
        }
        DBPPreferenceStore preferenceStore = getActivePreferenceStore();
        boolean closeSingleQuotes = preferenceStore.getBoolean(SQLPreferenceConstants.SQLEDITOR_CLOSE_SINGLE_QUOTES);
        boolean closeDoubleQuotes = preferenceStore.getBoolean(SQLPreferenceConstants.SQLEDITOR_CLOSE_DOUBLE_QUOTES);
        boolean closeBrackets = preferenceStore.getBoolean(SQLPreferenceConstants.SQLEDITOR_CLOSE_BRACKETS);

        sqlSymbolInserter.setCloseSingleQuotesEnabled(closeSingleQuotes);
        sqlSymbolInserter.setCloseDoubleQuotesEnabled(closeDoubleQuotes);
        sqlSymbolInserter.setCloseBracketsEnabled(closeBrackets);
    }

    public SQLEditorControl getEditorControlWrapper() {
        return editorControl;
    }

    @Override
    public void updatePartControl(IEditorInput input) {
        super.updatePartControl(input);
    }

    protected IOverviewRuler createOverviewRuler(ISharedTextColors sharedColors) {
        if (isOverviewRulerVisible()) {
            return super.createOverviewRuler(sharedColors);
        } else {
            return new OverviewRuler(getAnnotationAccess(), 0, sharedColors);
        }
    }

    @Override
    protected boolean isOverviewRulerVisible() {
        return false;
    }

    // Most left ruler
    @Override
    protected IVerticalRulerColumn createAnnotationRulerColumn(CompositeRuler ruler) {
        if (isAnnotationRulerVisible()) {
            return super.createAnnotationRulerColumn(ruler);
        } else {
            return new AnnotationRulerColumn(0, getAnnotationAccess());
        }
    }

    protected boolean isAnnotationRulerVisible() {
        return true;
    }

    @Override
    protected IVerticalRuler createVerticalRuler() {
        return hasVerticalRuler ? super.createVerticalRuler() : new VerticalRuler(0);
    }

    protected void setHasVerticalRuler(boolean hasVerticalRuler) {
        this.hasVerticalRuler = hasVerticalRuler;
    }

    protected ISharedTextColors getSharedColors() {
        return UIUtils.getSharedTextColors();
    }

    private void updateVerticalRulerColors() {
        if (!UIStyles.isDarkTheme()) {
            return;
        }
        IVerticalRuler verticalRuler = getVerticalRuler();
        if (verticalRuler == null) {
            return;
        }
        Control rulerControl = verticalRuler.getControl();
        if (rulerControl == null || rulerControl.isDisposed()) {
            return;
        }
        Color background = UIStyles.getDefaultTextBackground();
        rulerControl.setBackground(background);
        if (rulerControl instanceof Composite composite) {
            // Each ruler column owns a canvas that does not inherit the background on its own
            for (Control column : composite.getChildren()) {
                column.setBackground(background);
            }
        }
    }

    @Override
    protected void doSetInput(IEditorInput input) throws CoreException {
        if (getDocumentProvider() instanceof NonFileDocumentProvider) {
            setDocumentProvider((IDocumentProvider) null);
        }

        handleInputChange(input);

        final IFile file = GeneralUtils.adapt(input, IFile.class);
        if (file != null && SQLEditorUtils.isNewScriptFile(file)) {
            // Move cursor to the end of the file past script template
            UIUtils.asyncExec(() -> selectAndReveal(Integer.MAX_VALUE, 0));
        }

        super.doSetInput(input);
        // The pre-switch call above used the new input but the old document. Re-evaluate after the
        // input switch so occurrence setup sees the document that is actually installed.
        handleInputChange(getEditorInput());
        attachBigDocumentListener();
    }

    @Override
    public void doSave(IProgressMonitor progressMonitor) {
        try {
            super.doSave(progressMonitor);
        } catch (Exception e) {
            log.error("Error saving SQL editor");
        }

        handleInputChange(getEditorInput());
        // The saved file size may have crossed the large-document threshold.
        checkBigDocumentTransition();
    }

    protected void doTextEditorSave(DBRProgressMonitor monitor) {
        super.doSave(monitor.getNestedMonitor());
        // Auto-save bypasses doSave(), so the on-disk size must be re-checked here as well.
        checkBigDocumentTransition();
    }

    @Override
    protected ISourceViewer createSourceViewer(Composite parent, IVerticalRuler ruler, int styles) {
        fAnnotationAccess = getAnnotationAccess();
        fOverviewRuler = createOverviewRuler(getSharedColors());

        SQLEditorSourceViewer sourceViewer = createSourceViewer(parent, ruler, styles, fOverviewRuler);

        getSourceViewerDecorationSupport(sourceViewer);

        matchingCharacterPainter = new SQLMatchingCharacterPainter(sourceViewer, characterPairMatcher);
        matchingCharacterPainter.setColor(getSharedColors().getColor(
            PreferenceConverter.getColor(getPreferenceStore(), MATCHING_CHARACTER_COLOR)));
        matchingCharacterPainter.setHighlightCharacterAtCaretLocation(true);
        sourceViewer.addPainter(matchingCharacterPainter);

        return sourceViewer;
    }

    protected SourceViewerDecorationSupport getSourceViewerDecorationSupport(ISourceViewer viewer) {
        if (fSourceViewerDecorationSupport == null) {
            fSourceViewerDecorationSupport = new SQLSourceViewerDecorationSupport(
                viewer,
                getOverviewRuler(),
                getAnnotationAccess(),
                getSharedColors()
            );
            configureSourceViewerDecorationSupport(fSourceViewerDecorationSupport);
        }
        return fSourceViewerDecorationSupport;
    }

    protected void configureSourceViewerDecorationSupport(SourceViewerDecorationSupport support) {
        char[] matchChars = SQLConstants.BRACKETS; //which brackets to match
        try {
            characterPairMatcher = new SQLCharacterPairMatcher(
                this, matchChars,
                SQLParserPartitions.SQL_PARTITIONING,
                true
            );
        } catch (Throwable e) {
            // If we below Eclipse 4.2.1
            characterPairMatcher = new SQLCharacterPairMatcher(this, matchChars, SQLParserPartitions.SQL_PARTITIONING);
        }

/*
        support.setCharacterPairMatcher(characterPairMatcher);
        support.setMatchingCharacterPainterPreferenceKeys(
            SQLPreferenceConstants.MATCHING_BRACKETS,
            SQLPreferenceConstants.MATCHING_BRACKETS_COLOR,
            SQLPreferenceConstants.MATCHING_BRACKETS_HIGHLIGHT,
            null);//SQLPreferenceConstants.MATCHING_BRACKETS_HIGHLIGHT);
*/

        super.configureSourceViewerDecorationSupport(support);

        if (UIStyles.isDarkHighContrastTheme()) {
            support.setCursorLinePainterPreferenceKeys(
                AbstractDecoratedTextEditorPreferenceConstants.EDITOR_CURRENT_LINE,
                ThemeConstants.COLOR_SQL_RESULT_LINES_SELECTED
            );
        }
    }

    public ICharacterPairMatcher getCharacterPairMatcher() {
        return characterPairMatcher;
    }

    @NotNull
    private SQLEditorSourceViewer createSourceViewer(Composite parent, IVerticalRuler ruler, int styles, IOverviewRuler overviewRuler) {
        return new SQLEditorSourceViewer(
            parent,
            ruler,
            overviewRuler,
            true,
            styles,
            this::getActivePreferenceStore,
            this
        );
    }

    @Override
    protected IAnnotationAccess createAnnotationAccess() {
        return new SQLMarkerAnnotationAccess();
    }
/*
    protected void adjustHighlightRange(int offset, int length)
    {
        ISourceViewer viewer = getSourceViewer();
        if (viewer instanceof ITextViewerExtension5) {
            ITextViewerExtension5 extension = (ITextViewerExtension5) viewer;
            extension.exposeModelRange(new Region(offset, length));
        }
    }
*/

    @SuppressWarnings("unchecked")
    @Override
    public <T> T getAdapter(Class<T> required) {
        if (projectionSupport != null) {
            T adapter = projectionSupport.getAdapter(getSourceViewer(), required);
            if (adapter != null) {
                return adapter;
            }
        }
        if (ITemplatesPage.class.equals(required)) {
            return (T) getTemplatesPage();
        } else if (IContentOutlinePage.class.equals(required)) {
            return (T) getOverviewOutlinePage();
        }

        return super.getAdapter(required);
    }

    @NotNull
    public IContentOutlinePage getOverviewOutlinePage() {
        if ((outlinePage == null || outlinePage.getControl() == null || outlinePage.getControl().isDisposed())) {
            outlinePage = new SQLEditorOutlinePage(this);
        }
        return outlinePage;
    }

    public SQLTemplatesPage getTemplatesPage() {
        if (templatesPage == null) {
            templatesPage = new SQLTemplatesPage(this);
        }
        return templatesPage;
    }

    @Override
    public void dispose() {
        DBWorkbench.getPlatform().getPreferenceStore().removePropertyChangeListener(this);
        themeUpdateJob.cancel();
        if (this.semanticMarkersManager != null) {
            this.semanticMarkersManager.dispose();
        }
        if (this.backgroundParsingJob != null) {
            this.backgroundParsingJob.dispose();
        }
        this.occurrencesHighlighter.dispose();
/*
        if (this.activationListener != null) {
            Shell shell = this.getEditorSite().getShell();
            if (shell != null && !shell.isDisposed()) {
                shell.removeShellListener(this.activationListener);
            }
            this.activationListener = null;
        }
*/

        clearProblems(null);

        if (themeListener != null) {
            PlatformUI.getWorkbench().getThemeManager().removePropertyChangeListener(themeListener);
            themeListener = null;
        }

        SQLEditorSourceViewerConfiguration viewerConfiguration = getViewerConfiguration();
        if (viewerConfiguration != null) {
            viewerConfiguration.saveFoldingState();
            viewerConfiguration.dispose();
        }
        detachBigDocumentListener();

        super.dispose();
    }

    @Override
    protected void createActions() {
        super.createActions();

        ResourceBundle bundle = ResourceBundle.getBundle(SQLEditorMessages.BUNDLE_NAME);

        IAction action = new TextOperationAction(
            bundle,
            SQLEditorContributor.getActionResourcePrefix(SQLEditorContributor.ACTION_CONTENT_ASSIST_PROPOSAL),
            this,
            ISourceViewer.CONTENTASSIST_PROPOSALS
        );
        action.setActionDefinitionId(ITextEditorActionDefinitionIds.CONTENT_ASSIST_PROPOSALS);
        setAction(SQLEditorContributor.ACTION_CONTENT_ASSIST_PROPOSAL, action);

        action = new TextOperationAction(
            bundle,
            SQLEditorContributor.getActionResourcePrefix(SQLEditorContributor.ACTION_CONTENT_ASSIST_TIP),
            this,
            ISourceViewer.CONTENTASSIST_CONTEXT_INFORMATION
        );
        action.setActionDefinitionId(ITextEditorActionDefinitionIds.CONTENT_ASSIST_CONTEXT_INFORMATION);
        setAction(SQLEditorContributor.ACTION_CONTENT_ASSIST_TIP, action);

        action = new TextOperationAction(
            bundle,
            SQLEditorContributor.getActionResourcePrefix(SQLEditorContributor.ACTION_CONTENT_ASSIST_INFORMATION),
            this,
            ISourceViewer.INFORMATION
        );
        action.setActionDefinitionId(ITextEditorActionDefinitionIds.SHOW_INFORMATION);
        setAction(SQLEditorContributor.ACTION_CONTENT_ASSIST_INFORMATION, action);

        action = new TextOperationAction(
            bundle,
            SQLEditorContributor.getActionResourcePrefix(SQLEditorContributor.ACTION_CONTENT_FORMAT_PROPOSAL),
            this,
            ISourceViewer.FORMAT
        );
        action.setActionDefinitionId(BaseTextEditorCommands.CMD_CONTENT_FORMAT);
        setAction(SQLEditorContributor.ACTION_CONTENT_FORMAT_PROPOSAL, action);

        setAction(ITextEditorActionConstants.CONTEXT_PREFERENCES, new ShowPreferencesAction());
        IAction propertiesAction = new ShowPreferencesAction();
        propertiesAction.setActionDefinitionId(IWorkbenchCommandConstants.FILE_PROPERTIES);
        setAction(ITextEditorActionConstants.PROPERTIES, propertiesAction);

        SQLEditorCustomActions.registerCustomActions(this);
    }

    // Exclude input additions. Get rid of tons of crap from debug/team extensions
    @Override
    protected boolean isEditorInputIncludedInContextMenu() {
        return false;
    }

    @Override
    public void editorContextMenuAboutToShow(@NotNull IMenuManager menu) {
        menu.add(new GroupMarker(GROUP_SQL_ADDITIONS));

        super.editorContextMenuAboutToShow(menu);

        addAction(menu, GROUP_SQL_EXTRAS, SQLEditorContributor.ACTION_CONTENT_ASSIST_PROPOSAL);
        addAction(menu, GROUP_SQL_EXTRAS, SQLEditorContributor.ACTION_CONTENT_ASSIST_TIP);
        addAction(menu, GROUP_SQL_EXTRAS, SQLEditorContributor.ACTION_CONTENT_ASSIST_INFORMATION);
        menu.insertBefore(
            ITextEditorActionConstants.GROUP_COPY,
            ActionUtils.makeCommandContribution(getSite(), SQLEditorCommands.CMD_NAVIGATE_OBJECT)
        );

        TextViewer textViewer = getTextViewer();
        if (!isReadOnly() && textViewer != null && textViewer.isEditable()) {
            MenuManager formatMenu = new MenuManager(SQLEditorMessages.sql_editor_menu_format, "format");
            IAction formatAction = getAction(SQLEditorContributor.ACTION_CONTENT_FORMAT_PROPOSAL);
            if (formatAction != null) {
                formatMenu.add(formatAction);
            }
            formatMenu.add(ActionUtils.makeCommandContribution(getSite(), "org.jkiss.dbeaver.ui.editors.sql.morph.delimited.list"));
            formatMenu.add(getAction(ITextEditorActionConstants.UPPER_CASE));
            formatMenu.add(getAction(ITextEditorActionConstants.LOWER_CASE));
            formatMenu.add(ActionUtils.makeCommandContribution(getSite(), "org.jkiss.dbeaver.ui.editors.sql.trim.spaces"));
            formatMenu.add(ActionUtils.makeCommandContribution(getSite(), "org.jkiss.dbeaver.ui.editors.sql.trim.leading.spaces"));
            formatMenu.add(ActionUtils.makeCommandContribution(getSite(), "org.jkiss.dbeaver.ui.editors.sql.trim.trailing.spaces"));
            formatMenu.add(new Separator());
            formatMenu.add(ActionUtils.makeCommandContribution(getSite(), "org.jkiss.dbeaver.ui.editors.sql.word.wrap"));
            formatMenu.add(ActionUtils.makeCommandContribution(getSite(), "org.jkiss.dbeaver.ui.editors.sql.comment.single"));
            formatMenu.add(ActionUtils.makeCommandContribution(getSite(), "org.jkiss.dbeaver.ui.editors.sql.comment.multi"));
            menu.insertAfter(GROUP_SQL_ADDITIONS, formatMenu);
        }

        //menu.remove(IWorkbenchActionConstants.MB_ADDITIONS);
    }

    public void reloadSyntaxRules() {
        boolean largeDocument = isBigDocument();
        refreshParserServices();
        SQLRuleManager ruleManager = refreshSyntaxRulesAndContext();
        if (largeDocument) {
            List<Object> newPartitionerSignature = createPartitionerSignature();
            if (!hasSyntaxPartitioner()
                || !Objects.equals(newPartitionerSignature, partitionerSignature)) {
                refreshSyntaxPartitioner(ruleManager);
                partitionerSignature = newPartitionerSignature;
            }
        } else {
            refreshSyntaxPartitioner(ruleManager);
            // Recompute the signature lazily only if the document grows past the large-document threshold.
            partitionerSignature = null;
        }

        // Subscribe semantic consumers before reconciliation publishes the refreshed script elements.
        if (this.backgroundParsingJob != null) {
            this.backgroundParsingJob.setup();
        }
        // Update configuration
        if (getSourceViewerConfiguration() instanceof SQLEditorSourceViewerConfiguration configuration) {
            configuration.onDataSourceChange();
            configuration.refreshAutoActivation();
        }
        // Update the presentation repairers in place to apply the refreshed syntax rules and
        // the size-dependent string/quoted repairers without resetting undo history.
        // For large documents only refresh the visible region to avoid reprocessing the whole document on UI.
        refreshPresentationReconciler(!largeDocument);
        final IVerticalRuler verticalRuler = getVerticalRuler();
        if (verticalRuler != null) {
            verticalRuler.update();
        }

        refreshAdvancedServices();
    }

    private void refreshParserServices() {
        if (SQLEditorUtils.isSQLSyntaxParserApplied(this) && this.isAdvancedHighlightingEnabled()) {
            if (this.backgroundParsingJob == null) {
                this.backgroundParsingJob = new SQLBackgroundParsingJob(this);
            }
            if (getActivePreferenceStore().getBoolean(SQLPreferenceConstants.PROBLEM_MARKERS_ENABLED)
                && this.semanticMarkersManager == null) {
                this.semanticMarkersManager = new SQLEditorSemanticMarkersManager(this);
            }
        } else {
            if (this.backgroundParsingJob != null) {
                this.backgroundParsingJob.dispose();
                this.backgroundParsingJob = null;
            }
        }
        if (this.semanticMarkersManager != null && (
            this.backgroundParsingJob == null ||
                !this.getActivePreferenceStore().getBoolean(SQLPreferenceConstants.PROBLEM_MARKERS_ENABLED)
        )) {
            this.semanticMarkersManager.dispose();
            this.semanticMarkersManager = null;
        }
        this.foldingAvailable = isFoldingEnabled();
    }

    @NotNull
    private SQLRuleManager refreshSyntaxRulesAndContext() {
        SQLDialect dialect = getSQLDialect();
        IDocument document = getDocument();
        syntaxManager.init(dialect, getActivePreferenceStore());
        SQLRuleManager ruleManager = new SQLRuleManager(syntaxManager);
        ruleManager.loadRules(getDataSourceContainerForSyntaxRuleReloading(), !SQLEditorUtils.isSQLSyntaxParserApplied(this));
        ruleScanner.refreshRules(getDataSourceContainerForSyntaxRuleReloading(), ruleManager, this);
        if (getDataSource() != null) {
            parserContext = new SQLParserContext(getDataSource(), syntaxManager, ruleManager, document != null ? document : new Document());
        } else {
            parserContext = new SQLParserContext(
                getDataSourceContainerForSyntaxRuleReloading(),
                syntaxManager,
                ruleManager,
                document != null ? document : new Document()
            );
        }
        return ruleManager;
    }

    private void refreshSyntaxPartitioner(@NotNull SQLRuleManager ruleManager) {
        Runnable refresh = () -> refreshSyntaxPartitionerInternal(ruleManager);
        SQLEditorSourceViewerConfiguration configuration = getViewerConfiguration();
        if (isBigDocument() && configuration != null) {
            configuration.runWithSuppressedPresentation(refresh);
        } else {
            refresh.run();
        }
    }

    private void refreshSyntaxPartitionerInternal(@NotNull SQLRuleManager ruleManager) {
        IDocument document = getDocument();
        if (document instanceof IDocumentExtension3) {
            IDocumentPartitioner partitioner = new FastPartitioner(
                new SQLPartitionScanner(
                    getDataSource(),
                    getDataSourceContainerForSyntaxRuleReloading(),
                    getSQLDialect(),
                    ruleManager
                ),
                SQLParserPartitions.SQL_CONTENT_TYPES
            );
            partitioner.connect(document);
            try {
                ((IDocumentExtension3) document).setDocumentPartitioner(SQLParserPartitions.SQL_PARTITIONING, partitioner);
            } catch (Throwable e) {
                log.warn("Error setting SQL partitioner", e); //$NON-NLS-1$
            }

            ProjectionViewer projectionViewer = (ProjectionViewer) getSourceViewer();
            if (projectionViewer != null && projectionViewer.getAnnotationModel() != null && document.getLength() > 0) {
                // Refresh viewer
                //projectionViewer.getTextWidget().redraw();
                try {
                    projectionViewer.reinitializeProjection();
                } catch (Throwable ex) {
                    // We can catch OutOfMemory here for too big/complex documents
                    log.warn("Can't initialize SQL syntax projection", ex); //$NON-NLS-1$
                }
            }
        }
    }

    private boolean hasSyntaxPartitioner() {
        IDocument document = getDocument();
        if (!(document instanceof IDocumentExtension3 documentExtension)) {
            return true;
        }
        return documentExtension.getDocumentPartitioner(SQLParserPartitions.SQL_PARTITIONING) != null;
    }

    @NotNull
    private List<Object> createPartitionerSignature() {
        SQLDialect dialect = getSQLDialect();
        DBPDataSourceContainer container = getDataSourceContainerForSyntaxRuleReloading();
        Map<String, String> connectionProperties = null;
        if (container != null) {
            connectionProperties = copyProviderProperties(container.getConnectionConfiguration());
        }
        // Probe with the full rule set so the signature is stable across full/minimal parser modes.
        SQLRuleManager canonicalRuleManager = new SQLRuleManager(syntaxManager);
        canonicalRuleManager.loadRules(container, false);
        return Arrays.asList(
            container,
            dialect.getClass().getName(),
            syntaxManager.getControlCommandPrefix(),
            syntaxManager.getEscapeChar(),
            Arrays.deepToString(dialect.getIdentifierQuoteStrings()),
            Arrays.deepToString(dialect.getStringQuoteStrings()),
            Arrays.toString(dialect.getSingleLineComments()),
            String.valueOf(dialect.getMultiLineComments()),
            connectionProperties,
            createPartitionProbeSignature(canonicalRuleManager, container)
        );
    }

    @Nullable
    private static Map<String, String> copyProviderProperties(@Nullable DBPConnectionConfiguration configuration) {
        if (configuration == null || configuration.getProviderProperties() == null) {
            return null;
        }
        return new TreeMap<>(configuration.getProviderProperties());
    }

    @NotNull
    private String createPartitionProbeSignature(
        @NotNull SQLRuleManager ruleManager,
        @Nullable DBPDataSourceContainer container
    ) {
        String probeText = "SELECT 'str', \"quoted\", `backtick`, [bracket], 123; -- line\n"
            + "/* multi\ncomment */\n$tag$dollar$tag$ $plain$ @set x=y\n";
        Document probeDocument = new Document(probeText);
        SQLPartitionScanner scanner = new SQLPartitionScanner(
            getDataSource(),
            container,
            getSQLDialect(),
            ruleManager
        );
        scanner.setRange(probeDocument, 0, probeDocument.getLength());
        StringBuilder signature = new StringBuilder();
        try {
            var token = scanner.nextToken();
            while (!token.isEOF()) {
                signature.append(scanner.getTokenOffset())
                    .append(':')
                    .append(scanner.getTokenLength())
                    .append(':')
                    .append(token.getData())
                    .append(';');
                token = scanner.nextToken();
            }
        } catch (Exception e) {
            signature.append("error:").append(e.getClass().getName());
        }
        return signature.toString();
    }

    private void applyLargeDocumentTransition() {
        refreshParserServices();
        SQLRuleManager ruleManager = refreshSyntaxRulesAndContext();
        if (!bigDocument || !hasSyntaxPartitioner()) {
            // The document is now small; rebuild the partitioner so full control-command rules are restored.
            // On the opposite transition this would scan the whole huge document in the UI thread.
            refreshSyntaxPartitioner(ruleManager);
            partitionerSignature = createPartitionerSignature();
        } else if (partitionerSignature == null) {
            // Signature was deferred while the document was small; compute it without rebuilding the
            // already current partitioner.
            partitionerSignature = createPartitionerSignature();
        }
        if (this.backgroundParsingJob != null) {
            this.backgroundParsingJob.setup();
        }
        if (getSourceViewerConfiguration() instanceof SQLEditorSourceViewerConfiguration configuration) {
            configuration.refreshSyntaxContext();
            configuration.refreshAutoActivation();
            configuration.onLargeDocumentModeTransition(bigDocument);
        }
        refreshPresentationReconciler(!bigDocument);
        final IVerticalRuler verticalRuler = getVerticalRuler();
        if (verticalRuler != null) {
            verticalRuler.update();
        }
    }

    boolean hasActiveQuery() {
        IDocument document = getDocument();
        if (document == null) {
            return false;
        }
        ISelectionProvider selectionProvider = getSelectionProvider();
        if (selectionProvider == null) {
            return false;
        }
        ITextSelection selection = (ITextSelection) selectionProvider.getSelection();
        String selText = selection.getText();
        if (CommonUtils.isEmpty(selText) && selection.getOffset() >= 0 && selection.getOffset() < document.getLength()) {
            try {
                IRegion lineRegion = document.getLineInformationOfOffset(selection.getOffset());
                selText = document.get(lineRegion.getOffset(), lineRegion.getLength());
            } catch (BadLocationException e) {
                log.warn(e);
                return false;
            }
        }

        return !CommonUtils.isEmptyTrimmed(selText);
    }

    @Nullable
    public SQLScriptElement extractActiveQuery() {
        if (parserContext == null) {
            return null;
        }
        ITextSelection selection = (ITextSelection) getSelectionProvider().getSelection();
        if (selection instanceof IBlockTextSelection) {
            return SQLScriptParser.extractActiveQuery(parserContext, ((IBlockTextSelection) selection).getRegions());
        } else {
            return SQLScriptParser.extractActiveQuery(parserContext, selection.getOffset(), selection.getLength());
        }
    }

    public SQLScriptElement extractQueryAtPos(int currentPos) {
        return parserContext == null ? null : SQLScriptParser.extractQueryAtPos(parserContext, currentPos, false);
    }

    public SQLScriptElement extractNextQuery(boolean next) {
        if (parserContext == null) {
            return null;
        }
        ITextSelection selection = (ITextSelection) getSelectionProvider().getSelection();
        int offset = selection.getOffset();
        return SQLScriptParser.extractNextQuery(parserContext, offset, next);
    }

    @Nullable
    public List<SQLScriptElement> extractScriptQueries(
        int startOffset,
        int length,
        boolean scriptMode,
        boolean keepDelimiters,
        boolean parseParameters
    ) {
        return this.extractScriptQueries(startOffset, length, scriptMode, keepDelimiters, parseParameters, false);
    }

    @Nullable
    public List<SQLScriptElement> extractScriptQueries(
        int startOffset,
        int length,
        boolean scriptMode,
        boolean keepDelimiters,
        boolean parseParameters,
        boolean includeBatchDelimiterElements
    ) {
        if (parserContext == null) {
            return null;
        }

        return SQLScriptParser.extractScriptQueries(
            parserContext,
            startOffset,
            length,
            scriptMode,
            keepDelimiters,
            parseParameters,
            includeBatchDelimiterElements
        );
    }

    public SQLCompletionContext getCompletionContext() {
        return completionContext;
    }

    public void setCompletionContext(SQLCompletionContext completionContext) {
        this.completionContext = completionContext;
    }

    List<SQLQueryParameter> parseQueryParameters(SQLQuery query) {
        if (parserContext == null) {
            return null;
        }
        SQLParserContext context;
        if (getDataSource() != null) {
            context = new SQLParserContext(
                getDataSource(),
                parserContext.getSyntaxManager(),
                parserContext.getRuleManager(),
                new Document(query.getText())
            );
        } else {
            context = new SQLParserContext(
                getDataSourceContainerForSyntaxRuleReloading(),
                parserContext.getSyntaxManager(),
                parserContext.getRuleManager(),
                new Document(query.getText())
            );
        }
        return SQLScriptParser.parseParametersAndVariables(context, 0, query.getLength());
    }

    public boolean isDisposed() {
        return
            getSourceViewer() == null ||
                getSourceViewer().getTextWidget() == null ||
                getSourceViewer().getTextWidget().isDisposed();
    }

    @Nullable
    @Override
    public ICommentsSupport getCommentsSupport() {
        final SQLDialect dialect = getSQLDialect();
        return new ICommentsSupport() {
            @Nullable
            @Override
            public Pair<String, String> getMultiLineComments() {
                return dialect.getMultiLineComments();
            }

            @Override
            public String[] getSingleLineComments() {
                return dialect.getSingleLineComments();
            }
        };
    }

    protected String[] collectContextMenuPreferencePages() {
        String[] ids = super.collectContextMenuPreferencePages();
        return ArrayUtils.concatArrays(
            ids, new String[] {
                PrefPageSQLEditor.PAGE_ID,
                PrefPageSQLExecute.PAGE_ID,
                PrefPageSQLCodeEditing.PAGE_ID,
                PrefPageSQLCompletion.PAGE_ID,
                PrefPageSQLFormat.PAGE_ID,
                PrefPageSQLResources.PAGE_ID,
                PrefPageSQLTemplates.PAGE_ID
            }
        );
    }

    @Override
    public boolean visualizeError(@NotNull DBRProgressMonitor monitor, @NotNull Throwable error) {
        IDocument document = getDocument();
        String text = document == null ? "" : document.get();
        SQLQuery query = new SQLQuery(getDataSource(), text, 0, text.length());
        return visualizeQueryErrors(monitor, query, error, null);
    }

    /**
     * Error handling
     */
    boolean visualizeQueryErrors(
        @NotNull DBRProgressMonitor monitor,
        @NotNull SQLQuery query,
        @NotNull Throwable error,
        @Nullable SQLQuery originalQuery
    ) {
        try {
            DBCExecutionContext context = getExecutionContext();
            if (context == null) {
                return false;
            }
            boolean scrolled = false;
            DBPErrorAssistant errorAssistant = DBUtils.getAdapter(DBPErrorAssistant.class, context.getDataSource());
            if (errorAssistant != null) {
                DBPErrorAssistant.ErrorPosition[] positions = errorAssistant.getErrorPosition(
                    monitor, context, query.getText(), error);
                if (positions != null && positions.length > 0) {
                    int queryStartOffset = query.getOffset();
                    int queryLength = query.getLength();

                    for (int index = 0; index < positions.length; index++) {
                        DBPErrorAssistant.ErrorPosition pos = positions[index];
                        int errorOffset = 0;
                        if (pos.line < 0) {
                            if (pos.position >= 0) {
                                // Only position
                                errorOffset = queryStartOffset + pos.position;
                                final SQLWordPartDetector detector = new SQLWordPartDetector(
                                    getDocument(),
                                    getSyntaxManager(),
                                    errorOffset
                                );
                                final int length = detector.getLength() > 0
                                    ? detector.getLength()
                                    : queryLength - pos.position;
                                if (addProblem(GeneralUtils.getFirstMessage(error), new Position(errorOffset, length))) {
                                    scrolled = true;
                                } else if (index == 0) {
                                    getSelectionProvider().setSelection(new TextSelection(errorOffset, 0));
                                    scrolled = true;
                                }
                                if (originalQuery != null) {
                                    IDocument document = getDocument();
                                    if (document != null) {
                                        int errorLine = document.getLineOfOffset(errorOffset);
                                        if (errorLine >= 0) {
                                            // Start position of the getLineOfOffset method is 0 but SQL Editor lines start from the 1
                                            pos.line = errorLine + 1;
                                        }
                                    }
                                }
                            }
                        } else {
                            // Line + position
                            IDocument document = getDocument();
                            if (document != null) {
                                int startLine = document.getLineOfOffset(queryStartOffset);
                                errorOffset = document.getLineOffset(startLine + pos.line);
                                int errorLength;
                                if (pos.position >= 0) {
                                    errorOffset += pos.position;
                                    errorLength = 1;
                                } else {
                                    errorLength = document.getLineLength(startLine + pos.line);
                                }
                                if (errorOffset < queryStartOffset) {
                                    errorOffset = queryStartOffset;
                                }
                                if (errorLength > queryLength) {
                                    errorLength = queryLength;
                                }
                                if (errorOffset >= queryStartOffset + queryLength) {
                                    // This may happen if error position was incorrectly detected.
                                    // E.g. in SQL Server when actual error happened in some stored procedure.
                                    errorOffset = queryStartOffset + queryLength - 1;
                                }
                                // Try to add a problem marker, otherwise select text containing error if it's the first error
                                if (addProblem(GeneralUtils.getFirstMessage(error), new Position(errorOffset, errorLength))) {
                                    scrolled = true;
                                } else if (index == 0) {
                                    getSelectionProvider().setSelection(new TextSelection(errorOffset, errorLength));
                                    scrolled = true;
                                }
                            }
                        }
                        if (originalQuery != null) {
                            originalQuery.addExtraErrorMessage(
                                "\n" + SQLEditorMessages.sql_editor_error_position + ":" + (pos.line > 0 ? " line: " + pos.line : "") +
                                    (pos.position > 0 ? " pos: " + pos.position : ""));
                            if (index == 0) {
                                lastQueryErrorPosition = errorOffset;
                            }
                        }
                    }
                }
            }
            return scrolled;
            //            if (!scrolled) {
            //                // Can't position on error - let's just select entire problem query
            //                showStatementInEditor(result.getStatement(), true);
            //            }
        } catch (Exception e) {
            log.warn("Error positioning on query error", e);
            return false;
        }
    }

    protected boolean addProblem(@Nullable String message, @NotNull Position position) {
        if (!getActivePreferenceStore().getBoolean(SQLPreferenceConstants.PROBLEM_MARKERS_ENABLED)) {
            return false;
        }

        final IResource resource = GeneralUtils.adapt(getEditorInput(), IResource.class);
        final IAnnotationModel annotationModel = getAnnotationModel();

        if (resource == null || annotationModel == null) {
            return false;
        }

        try {
            final IMarker marker = resource.createMarker(SQLProblemAnnotation.MARKER_TYPE);
            marker.setAttribute(IMarker.SEVERITY, IMarker.SEVERITY_ERROR);
            marker.setAttribute(IMarker.MESSAGE, message);
            marker.setAttribute(IMarker.TRANSIENT, true);
            // For some reason, these two cause the annotation to de-sync from this marker:
            // MarkerUtilities.setCharStart(marker, position.offset);
            // MarkerUtilities.setCharEnd(marker, position.offset + position.length);
            annotationModel.addAnnotation(new SQLProblemAnnotation(marker), position);
        } catch (CoreException e) {
            log.error("Error creating problem marker", e);
        }

        // We don't want to show this view every time because it makes everyone mad.
        // But there's a catch: the user can't remove the annotation outside of this
        // view, and also can't open this view without knowing about it in advance.
        // Should we display a confirmation dialog with "Remember my choice" option?

        /*
        try {
            UIUtils.getActiveWorkbenchWindow().getActivePage().showView(IPageLayout.ID_PROBLEM_VIEW, null, IWorkbenchPage.VIEW_VISIBLE);
        } catch (PartInitException e) {
            log.debug("Error opening problem view", e);
        }
        */

        return true;
    }

    protected void clearProblems(@Nullable SQLQuery query) {
        if (query == null) {
            final IResource resource = GeneralUtils.adapt(getEditorInput(), IResource.class);

            if (resource != null && resource.exists()) {
                try {
                    resource.deleteMarkers(SQLProblemAnnotation.MARKER_TYPE, false, IResource.DEPTH_ONE);
                } catch (CoreException e) {
                    log.error("Error deleting problem markers", e);
                }
            }
        } else {
            final IAnnotationModel annotationModel = getAnnotationModel();

            if (annotationModel != null) {
                for (Iterator<Annotation> it = annotationModel.getAnnotationIterator(); it.hasNext(); ) {
                    final Annotation annotation = it.next();

                    if (annotation instanceof SQLProblemAnnotation) {
                        final Position position = annotationModel.getPosition(annotation);

                        if (position.overlapsWith(query.getOffset(), query.getLength()) ||
                            (!position.isDeleted() && query.getOffset() + query.getLength() == position.getOffset() + position.getLength())
                        ) {
                            // We need to delete markers though. Maybe only when there is no line position?
                            try {
                                ((SQLProblemAnnotation) annotation).getMarker().delete();
                            } catch (CoreException e) {
                                log.error("Error deleting problem marker", e);
                            }
                            annotationModel.removeAnnotation(annotation);
                        }
                    }
                }
            }
        }
    }

    public boolean isFoldingEnabled() {
        return SQLEditorUtils.isSQLSyntaxParserApplied(this)
            && DBWorkbench.getPlatform().getPreferenceStore().getBoolean(SQLPreferenceConstants.FOLDING_ENABLED);
    }

    /**
     * Updates the status fields for the given category.
     *
     * @param category the category
     * @since 2.0
     */
    protected void updateStatusField(String category) {
        if (STATS_CATEGORY_SELECTION_STATE.equals(category)) {
            IStatusField field = getStatusField(category);
            if (field != null) {
                StringBuilder txt = new StringBuilder("Sel: ");
                ISelection selection = getSelectionProvider().getSelection();
                if (selection instanceof ITextSelection textSelection) {
                    txt.append(textSelection.getLength()).append(" | ");
                    if (textSelection.getLength() <= 0) {
                        txt.append(0);
                    } else {
                        txt.append(textSelection.getEndLine() - textSelection.getStartLine() + 1);
                    }
                }
                field.setText(txt.toString());
            }
        } else {
            super.updateStatusField(category);
        }
    }

    @Override
    public void preferenceChange(PreferenceChangeEvent event) {
        switch (event.getProperty()) {
            case SQLPreferenceConstants.SQLEDITOR_CLOSE_SINGLE_QUOTES:
                sqlSymbolInserter.setCloseSingleQuotesEnabled(CommonUtils.toBoolean(event.getNewValue()));
                return;
            case SQLPreferenceConstants.SQLEDITOR_CLOSE_DOUBLE_QUOTES:
                sqlSymbolInserter.setCloseDoubleQuotesEnabled(CommonUtils.toBoolean(event.getNewValue()));
                return;
            case SQLPreferenceConstants.SQLEDITOR_CLOSE_BRACKETS:
                sqlSymbolInserter.setCloseBracketsEnabled(CommonUtils.toBoolean(event.getNewValue()));
                return;
            case SQLPreferenceConstants.FOLDING_ENABLED: {
                final ProjectionAnnotationModel annotationModel = this.getProjectionAnnotationModel();
                if (annotationModel != null) {
                    annotationModel.removeAllAnnotations();
                    this.reloadSourceViewerConfiguration();
                }
                this.foldingAvailable = isFoldingEnabled();
                return;
            }
            case SQLPreferenceConstants.PROBLEM_MARKERS_ENABLED:
                this.clearProblems(null);
                return;
            case SQLPreferenceConstants.MARK_OCCURRENCES_UNDER_CURSOR:
            case SQLPreferenceConstants.MARK_OCCURRENCES_FOR_SELECTION:
                occurrencesHighlighter.updateInput(this.getEditorInput());
            case SQLPreferenceConstants.SQL_FORMAT_BOLD_KEYWORDS:
            case SQLPreferenceConstants.SQL_FORMAT_ACTIVE_QUERY:
            case SQLPreferenceConstants.SQL_FORMAT_EXTRACT_FROM_SOURCE:
            case ModelPreferences.META_DISABLE_EXTRA_READ:
            case SQLPreferenceConstants.TRACK_SCRIPT_VARIABLES:
            case SQLPreferenceConstants.READ_METADATA_FOR_SEMANTIC_ANALYSIS:
            case ModelPreferences.SQL_FORMAT_KEYWORD_CASE:
            case ModelPreferences.SQL_FORMAT_LF_BEFORE_COMMA:
            case ModelPreferences.SQL_FORMAT_BREAK_BEFORE_CLOSE_BRACKET:
            case ModelPreferences.SQL_FORMAT_INSERT_DELIMITERS_IN_EMPTY_LINES:
            case AbstractDecoratedTextEditorPreferenceConstants.EDITOR_TAB_WIDTH:
            case AbstractDecoratedTextEditorPreferenceConstants.EDITOR_SPACES_FOR_TABS:
                this.reloadSyntaxRules();
                return;
            case SQLPreferenceConstants.SCRIPT_BIG_FILE_LENGTH_BOUNDARY:
                checkBigDocumentTransition();
                return;
            case SQLPreferenceConstants.ADVANCED_HIGHLIGHTING_ENABLE:
                this.reloadSourceViewerConfiguration();
                this.reloadSyntaxRules();
                if (this.outlinePage != null) {
                    this.outlinePage.refresh();
                }
                return;
        }
    }

    public void refreshAdvancedServices() {
        if (this.outlinePage != null) {
            this.outlinePage.refresh();
        }
        if (this.semanticMarkersManager != null) {
            this.semanticMarkersManager.refresh();
        }
    }

    private void reloadSourceViewerConfiguration() {
        SourceViewerConfiguration configuration = this.getSourceViewerConfiguration();
        SQLEditorSourceViewer sourceViewer = (SQLEditorSourceViewer) this.getSourceViewer();
        sourceViewer.unconfigure();
        sourceViewer.configure(configuration);
    }

    private void refreshPresentationReconciler(boolean wholeDocument) {
        if (getSourceViewerConfiguration() instanceof SQLEditorSourceViewerConfiguration configuration) {
            configuration.refreshPresentationReconciler(wholeDocument);
        }
    }

    void setLastQueryErrorPosition(int lastQueryErrorPosition) {
        this.lastQueryErrorPosition = lastQueryErrorPosition;
    }

    int getLastQueryErrorPosition() {
        return lastQueryErrorPosition;
    }

    protected boolean isNavigationTarget(Annotation annotation) {
        if (annotation instanceof SpellingAnnotation) {
            // Iterate over spelling problems only if we do not have problems
            for (Iterator<Annotation> i = getAnnotationModel().getAnnotationIterator(); i.hasNext(); ) {
                Annotation anno = i.next();
                if (anno instanceof SQLProblemAnnotation) {
                    return false;
                }
            }
            return true;
        }
        return super.isNavigationTarget(annotation);
    }

    @Nullable
    protected DBPDataSourceContainer getDataSourceContainerForSyntaxRuleReloading() {
        DBPDataSource dataSource = getDataSource();
        return dataSource == null ? null : dataSource.getContainer();
    }

    /// /////////////////////////////////////////////////////
    // Brackets

    protected class ShowPreferencesAction extends Action {
        ShowPreferencesAction() {
            super(SQLEditorMessages.editor_sql_preference, DBeaverIcons.getImageDescriptor(UIIcon.CONFIGURATION));
        }  //$NON-NLS-1$

        public void run() {
            Shell shell = getSourceViewer().getTextWidget().getShell();
            if (shell == null || !shell.isDisposed()) {
                // Unassociated consoles still have editor properties, but no connection-specific properties.
                boolean hasDataSource = SQLEditorBase.this instanceof SQLEditor sqlEditor
                    ? sqlEditor.getDataSourceContainer() != null
                    : EditorUtils.getInputDataSource(getEditorInput()) != null;
                Object target = hasDataSource ? getEditorInput() : SQLEditorBase.this;
                PropertyDialog dialog = PropertyDialog.createDialogOn(shell, null, new StructuredSelection(target));
                if (dialog != null) {
                    dialog.open();
                }
            }
        }
    }

    private static class NonFileDocumentProvider extends SQLObjectDocumentProvider {

        private final StringEditorInput editorInput;

        public NonFileDocumentProvider(SQLEditorBase editor, StringEditorInput editorInput) {
            super(editor);
            this.editorInput = editorInput;
        }

        @Override
        protected String loadSourceText(DBRProgressMonitor monitor) throws DBException {
            return editorInput.getBuffer().toString();
        }

        @Override
        protected void saveSourceText(DBRProgressMonitor monitor, String text) throws DBException {
            editorInput.setText(text);
        }

        @Override
        public boolean isReadOnly(Object element) {
            if (element instanceof AbstractStorageEditorInput) {
                return ((AbstractStorageEditorInput) element).isReadOnly();
            }
            return editorInput.isReadOnly();
        }
    }
}
