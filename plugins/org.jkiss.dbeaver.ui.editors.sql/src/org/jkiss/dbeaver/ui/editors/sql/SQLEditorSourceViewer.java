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

import org.eclipse.jface.text.*;
import org.eclipse.jface.text.hyperlink.IHyperlinkPresenter;
import org.eclipse.jface.text.source.Annotation;
import org.eclipse.jface.text.source.IOverviewRuler;
import org.eclipse.jface.text.source.IVerticalRuler;
import org.eclipse.jface.text.source.projection.ProjectionAnnotation;
import org.eclipse.jface.text.source.projection.ProjectionAnnotationModel;
import org.eclipse.jface.text.source.projection.ProjectionViewer;
import org.eclipse.swt.custom.ST;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.custom.VerifyKeyListener;
import org.eclipse.swt.events.VerifyEvent;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Composite;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.ui.contentassist.ContentAssistUtils.ProposalActivationKey;
import org.jkiss.dbeaver.ui.editors.sql.syntax.SQLContentAssistant;

import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.function.Supplier;

public class SQLEditorSourceViewer extends ProjectionViewer {

    private static final Log log = Log.getLog(SQLEditorSourceViewer.class);

    private final LinkedList<VerifyKeyListener> verifyKeyListeners = new LinkedList<>();
    private final Supplier<DBPPreferenceStore> currentPrefStoreSupplier;

    @NotNull
    private final SQLEditorBase sqlEditor;
    
    /**
     * Creates an instance of this class with the given parameters.
     *
     * @param parent the SWT parent control
     * @param ruler the vertical ruler (annotation area)
     * @param overviewRuler the overview ruler
     * @param showsAnnotationOverview <code>true</code> if the overview ruler should be shown
     * @param styles the SWT style bits
     * @param sqlEditor editor
     */
    public SQLEditorSourceViewer(
        @NotNull Composite parent,
        @Nullable IVerticalRuler ruler,
        @Nullable IOverviewRuler overviewRuler,
        boolean showsAnnotationOverview,
        int styles,
        @NotNull Supplier<DBPPreferenceStore> currentPrefStoreSupplier,
        @NotNull SQLEditorBase sqlEditor
    ) {
        super(parent, ruler, overviewRuler, showsAnnotationOverview, styles);
        this.currentPrefStoreSupplier = currentPrefStoreSupplier;
        this.sqlEditor = sqlEditor;
    }

    @NotNull
    public SQLEditorBase getSqlEditor() {
        return this.sqlEditor;
    }

    void refreshTextSelection() {
        ITextSelection selection = (ITextSelection) getSelection();
        fireSelectionChanged(selection.getOffset(), selection.getLength());
    }

    @Override
    protected StyledText createTextWidget(Composite parent, int styles) {
        StyledText textWidget = super.createTextWidget(parent, styles);
        textWidget.addListener(ST.VerifyKey, event -> {
            // Accept visible completion proposals with Tab (#2316), preserving linked template field navigation otherwise.
            switch (event.type) {
                case ST.VerifyKey: {
                    if (event.character == '\t'
                        && fContentAssistant instanceof SQLContentAssistant assistant
                        && assistant.isProposalPopupActive()
                        && ProposalActivationKey.fromPreferences(currentPrefStoreSupplier.get()).acceptsTab()
                    ) {
                        VerifyEvent verifyEvent = new VerifyEvent(event);
                        verifyEvent.character = '\n';
                        for (VerifyKeyListener listener : List.copyOf(verifyKeyListeners)) {
                            listener.verifyKey(verifyEvent);
                        }
                        event.doit = verifyEvent.doit;
                    }
                    break;
                }
                default:
                    break;
            }
        });
        
        //textWidget.setAlwaysShowScrollBars(false);
        return textWidget;
    }
    
    private boolean expandAnnotationsContaining(@NotNull ProjectionAnnotationModel projectionAnnotationModel, int offset) {
        Iterator<Annotation> it = projectionAnnotationModel.getAnnotationIterator(offset, 0, true, true);
        
        boolean expanded = false;
        while (it.hasNext()) {
            Annotation annotation = it.next();
            if (annotation instanceof ProjectionAnnotation p && p.isCollapsed()) {
                Position position = projectionAnnotationModel.getPosition(annotation);
                if (position != null && position.includes(offset)) {
                    expanded = true;
                    projectionAnnotationModel.expand(annotation);
                }
            }
        }
        return expanded;
    }
    
    @Override
    public boolean exposeModelRange(@NotNull IRegion modelRange) {
        if (isProjectionMode()) {
            // Underlying default implementation was
            //     return projectionAnnotationModel.expandAll(modelRange.getOffset(), modelRange.getLength());
            // , which is wrong because we don't want to expand annotations completely covered by the given range.
            // We only want to expand annotations preventing the user from observation of the given range boundaries,
            // so get the annotations intersecting range start end range end positions, and then expand them.
            
            ProjectionAnnotationModel projectionAnnotationModel = this.getProjectionAnnotationModel();
            
            boolean a = this.expandAnnotationsContaining(projectionAnnotationModel, modelRange.getOffset());
            boolean b = this.expandAnnotationsContaining(projectionAnnotationModel, modelRange.getOffset() + modelRange.getLength());
            boolean expanded = a | b;
            if (expanded) {
                projectionAnnotationModel.modifyAnnotations(null, null, null);
            }
            
            return expanded;
        }

        if (!overlapsWithVisibleRegion(modelRange.getOffset(), modelRange.getLength())) {
            resetVisibleRegion();
            return true;
        }

        return false;
    }

    // Let source viewer reconfiguration possible (https://dbeaver.io/forum/viewtopic.php?f=2&t=2939)
    public void setHyperlinkPresenter(IHyperlinkPresenter hyperlinkPresenter) throws IllegalStateException {
        if (fHyperlinkManager != null) {
            fHyperlinkManager.uninstall();
            fHyperlinkManager = null;
        }
        super.setHyperlinkPresenter(hyperlinkPresenter);
    }
    
    @Override
    public void prependVerifyKeyListener(VerifyKeyListener listener) {
        if (listener != null) {
            verifyKeyListeners.addFirst(listener);
        }
        super.prependVerifyKeyListener(listener);
    }
    
    @Override
    public void appendVerifyKeyListener(VerifyKeyListener listener) {
        if (listener != null) {
            verifyKeyListeners.addLast(listener);
        }
        super.appendVerifyKeyListener(listener);
    }
    
    @Override
    public void removeVerifyKeyListener(VerifyKeyListener listener) {
        if (listener != null) {
            verifyKeyListeners.remove(listener);
        }
        super.removeVerifyKeyListener(listener);
    }

    @Override
    public void doOperation(int operation) {
        // A block selection is restored by the source viewer itself
        if (operation == FORMAT && getDocument() != null && getTextWidget() != null
            && !getTextWidget().getBlockSelection()) {
            formatKeepingSelection();
            return;
        }
        super.doOperation(operation);
    }

    /**
     * Formats the text and keeps the caret and the selection at the same places in the formatted text.
     * The formatter replaces the text at once, so document positions do not survive it.
     */
    private void formatKeepingSelection() {
        IDocument document = getDocument();
        StyledText textWidget = getTextWidget();
        Point selection = getSelectedRange();
        boolean caretAtStart = selection.y > 0 && textWidget.getCaretOffset() == textWidget.getSelection().x;
        String text = document.get();
        try {
            super.doOperation(FORMAT);
        } catch (RuntimeException e) {
            // The text was restored, restore the selection too
            if (text.equals(document.get())) {
                selectRange(selection, caretAtStart);
            }
            throw e;
        }
        // The formatter replaces the text even if nothing changed, so the selection is always mapped
        SQLFormatOffsetMapper mapper = new SQLFormatOffsetMapper(text, document.get());
        int end = mapper.map(selection.x + selection.y);
        int start = selection.y == 0 ? end : Math.min(mapper.map(selection.x), end);
        selectRange(new Point(start, end - start), caretAtStart);
        revealRange(caretAtStart ? start : end, 0);
    }

    private void selectRange(@NotNull Point selection, boolean caretAtStart) {
        if (caretAtStart) {
            setSelectedRange(selection.x + selection.y, -selection.y);
        } else {
            setSelectedRange(selection.x, selection.y);
        }
    }

    @Override
    public boolean canDoOperation(int operation) {
        if (getTextWidget() == null) {
            return false;
        }
        if (operation == COPY) {
            return true;
        }
        if (operation == CUT) {
            return isEditable();
        }
        return super.canDoOperation(operation);
    }

    @Override
    protected void copyMarkedRegion(boolean delete) {
        Point selection = getSelectedRange();

        if (selection.y != 0) {
            super.copyMarkedRegion(delete);
            return;
        }

        try {
            IDocument document = getDocument();
            int caretOffset = selection.x;
            int line = document.getLineOfOffset(caretOffset);

            IRegion lineInfo = document.getLineInformation(line);

            String lineDelimiter = document.getLineDelimiter(line);
            int delimiterLength = lineDelimiter != null ? lineDelimiter.length() : 0;

            setSelectedRange(lineInfo.getOffset(), lineInfo.getLength() + delimiterLength);

            if (delete) {
                getTextWidget().cut();
            } else {
                getTextWidget().copy();
            }
        } catch (BadLocationException e) {
            log.error("Error selecting current line for copy/cut operation", e);
            super.copyMarkedRegion(delete);
        }
    }
}
