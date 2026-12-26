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
package org.jkiss.dbeaver.ui.editors.sql.syntax;

import org.eclipse.jface.text.DocumentEvent;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.IDocumentExtension4;
import org.eclipse.jface.text.IDocumentListener;
import org.eclipse.jface.text.ITextSelection;
import org.eclipse.jface.text.ITextViewer;
import org.eclipse.jface.text.ITextViewerExtension;
import org.eclipse.jface.text.contentassist.ContentAssistEvent;
import org.eclipse.jface.text.contentassist.ContentAssistant;
import org.eclipse.jface.text.contentassist.ICompletionProposal;
import org.eclipse.jface.text.contentassist.ICompletionProposalExtension2;
import org.eclipse.jface.viewers.ISelectionChangedListener;
import org.eclipse.jface.viewers.ISelectionProvider;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.VerifyKeyListener;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.sql.completion.SQLCompletionHelper;
import org.jkiss.dbeaver.model.sql.completion.SQLCompletionProposalBase;
import org.jkiss.dbeaver.model.sql.completion.SQLCompletionRequest;
import org.jkiss.dbeaver.model.sql.parser.SQLWordPartDetector;
import org.jkiss.dbeaver.model.sql.semantics.completion.SQLQueryCompletionProposal;
import org.jkiss.dbeaver.ui.contentassist.ContentAssistUtils.ProposalActivationKey;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditorBase;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditorUtils;
import org.jkiss.dbeaver.ui.editors.sql.SQLPreferenceConstants;

import java.util.Collection;
import java.util.List;

/**
 * SQL Completion proposal
 */
public class SQLContentAssistant extends ContentAssistant {

    private final SQLEditorBase editor;

    private SQLCompletionSorterUI sorter;

    private IDocument completionDocument;
    private ISelectionProvider completionSelectionProvider;
    private int completionRegionStart = -1;
    private int completionRegionEnd = -1;
    private ITextViewer installedTextViewer;
    private List<ICompletionProposalExtension2> regularTableProposals = List.of();
    @Nullable
    private SQLCompletionRequest partitionFilteredRequest;
    @Nullable
    private CompletionOrigin partitionRefreshOrigin;
    @Nullable
    private PartitionRefresh pendingPartitionRefresh;

    private record CompletionOrigin(int offset, boolean simpleMode) {
    }

    private record PartitionRefresh(@NotNull DocumentEvent event, int offset, @NotNull CompletionOrigin origin) {
        private boolean matches(@NotNull ITextViewer viewer) {
            return viewer.getDocument() == event.getDocument()
                && viewer.getSelectedRange().x == offset && viewer.getSelectedRange().y == 0
                && (!(event.getDocument() instanceof IDocumentExtension4 document)
                    || document.getModificationStamp() == event.getModificationStamp());
        }
    }

    private final VerifyKeyListener proposalActivationKeyListener;

    private final IDocumentListener completionDocumentListener = new IDocumentListener() {
        @Override
        public void documentAboutToBeChanged(DocumentEvent event) {
            int changeStart = event.getOffset();
            int changeEnd = changeStart + event.getLength();
            if (changeStart < completionRegionStart ||
                changeStart > completionRegionEnd ||
                changeEnd > completionRegionEnd
            ) {
                hide();
            } else {
                completionRegionEnd += (event.getText() == null ? 0 : event.getText().length()) - event.getLength();
            }
        }

        @Override
        public void documentChanged(DocumentEvent event) {
            SQLCompletionRequest request = partitionFilteredRequest;
            ITextViewer viewer = installedTextViewer;
            String text = event.getText();
            if (request == null || viewer == null || !isProposalPopupActive() || text == null || text.isEmpty()
                || text.chars().anyMatch(c -> c == request.getWordDetector().getStructSeparator()
                    || !request.getWordDetector().isPlainWordPart((char) c))
            ) {
                return;
            }
            int offset = event.getOffset() + text.length();
            SQLWordPartDetector detector = new SQLWordPartDetector(event.getDocument(), request.getContext().getSyntaxManager(), offset);
            String[] nameParts = detector.splitWordPart();
            String identifier = nameParts.length == 0 ? "" : nameParts[nameParts.length - 1];
            boolean searchInsideNames = request.getContext().isSearchInsideNames();
            // A qualified replacement can still validate through its schema or alias after the table stops matching.
            if (regularTableProposals.stream().anyMatch(proposal ->
                (!(proposal instanceof SQLCompletionProposalBase legacy)
                    || SQLCompletionHelper.matchesLegacyObjectName(legacy.getObject(), identifier, detector, searchInsideNames))
                    && proposal.validate(event.getDocument(), offset, event)
            )) {
                return;
            }
            var display = viewer.getTextWidget().getDisplay();
            PartitionRefresh refresh = new PartitionRefresh(event, offset, new CompletionOrigin(completionRegionStart, request.isSimpleMode()));
            pendingPartitionRefresh = refresh;
            // JFace queues its own validation of the old list from a document listener.
            // Let that finish (and possibly start a new session) before refreshing the popup.
            display.asyncExec(() -> display.asyncExec(() -> refreshPartitionProposals(viewer, refresh)));
        }
    };
    private final ISelectionChangedListener completionSelectionListener = event -> {
        if (event.getSelection() instanceof ITextSelection selection) {
            int selectionStart = selection.getOffset();
            int selectionEnd = selectionStart + selection.getLength();
            if (selectionStart < completionRegionStart || selectionEnd > completionRegionEnd) {
                hide();
            }
        }
    };

    public SQLContentAssistant(@NotNull SQLEditorBase editor) {
        super(); // Sync. Maybe we should make it async
        this.editor = editor;
        this.proposalActivationKeyListener = event -> {
            if (event.keyCode == SWT.ESC) {
                pendingPartitionRefresh = null;
            }
            if (!isProposalPopupActive()) {
                return;
            }
            var activationKey = ProposalActivationKey.fromPreferences(editor.getActivePreferenceStore());
            boolean tabPressed = event.character == '\t' || event.keyCode == '\t';
            boolean enterPressed = !tabPressed && (event.character == '\r' || event.character == '\n');
            if (enterPressed && !activationKey.acceptsEnter() || tabPressed && !activationKey.acceptsTab()) {
                hide();
            }
        };
        enableColoredLabels(true);
    }

    @Override
    public boolean isProposalPopupActive() {
        return super.isProposalPopupActive();
    }

    @Override
    public void install(@NotNull ITextViewer textViewer) {
        super.install(textViewer);
        installedTextViewer = textViewer;
        promoteProposalActivationKeyListener();
    }

    private void promoteProposalActivationKeyListener() {
        if (installedTextViewer instanceof ITextViewerExtension textViewerExtension) {
            textViewerExtension.removeVerifyKeyListener(proposalActivationKeyListener);
            textViewerExtension.prependVerifyKeyListener(proposalActivationKeyListener);
        }
    }

    public void assistSessionStarted(@NotNull ContentAssistEvent event) {
        // JFace can reopen the popup on its own when filtering removes every proposal.
        if (event.isAutoActivated && pendingPartitionRefresh != null && installedTextViewer != null
            && pendingPartitionRefresh.matches(installedTextViewer)
        ) {
            partitionRefreshOrigin = pendingPartitionRefresh.origin();
        }
        pendingPartitionRefresh = null;
        promoteProposalActivationKeyListener();
        if (this.sorter != null) {
            this.sorter.refreshSettings();
        }
    }

    @Override
    public void uninstall() {
        if (installedTextViewer instanceof ITextViewerExtension textViewerExtension) {
            textViewerExtension.removeVerifyKeyListener(proposalActivationKeyListener);
        }
        clearCompletionRegion();
        pendingPartitionRefresh = null;
        installedTextViewer = null;
        super.uninstall();
    }

    public void setCompletionRegionOffset(
        int offset,
        @NotNull SQLCompletionRequest request,
        @NotNull Collection<ICompletionProposal> proposalsAfterPartitionFiltering
    ) {
        CompletionOrigin refreshOrigin = partitionRefreshOrigin;
        clearCompletionRegion();
        pendingPartitionRefresh = null;
        IDocument document = this.editor.getDocument();
        if (document == null) {
            return;
        }

        this.completionDocument = document;
        this.partitionRefreshOrigin = refreshOrigin;
        this.completionRegionStart = refreshOrigin == null ? offset : refreshOrigin.offset();
        this.completionRegionEnd = offset;
        if (!proposalsAfterPartitionFiltering.isEmpty()) {
            this.partitionFilteredRequest = request;
            this.regularTableProposals = proposalsAfterPartitionFiltering.stream()
                .filter(p -> p instanceof SQLQueryCompletionProposal semantic
                    ? SQLCompletionHelper.isNonPartitionTableOrView(semantic.getObject())
                    : p instanceof SQLCompletionProposalBase legacy && SQLCompletionHelper.isNonPartitionTableOrView(legacy.getObject()))
                .filter(ICompletionProposalExtension2.class::isInstance)
                .map(ICompletionProposalExtension2.class::cast)
                .toList();
        }
        this.completionDocument.addDocumentListener(this.completionDocumentListener);
        if (this.editor.getTextViewer() != null) {
            this.completionSelectionProvider = this.editor.getTextViewer().getSelectionProvider();
            if (this.completionSelectionProvider != null) {
                this.completionSelectionProvider.addSelectionChangedListener(this.completionSelectionListener);
            }
        }
    }

    public void clearCompletionRegion() {
        if (this.completionDocument != null) {
            this.completionDocument.removeDocumentListener(this.completionDocumentListener);
            this.completionDocument = null;
        }
        if (this.completionSelectionProvider != null) {
            this.completionSelectionProvider.removeSelectionChangedListener(this.completionSelectionListener);
            this.completionSelectionProvider = null;
        }
        this.completionRegionStart = -1;
        this.completionRegionEnd = -1;
        this.partitionFilteredRequest = null;
        this.regularTableProposals = List.of();
        this.partitionRefreshOrigin = null;
    }

    boolean getCompletionSimpleMode(boolean simpleMode) {
        return partitionRefreshOrigin == null ? simpleMode : partitionRefreshOrigin.simpleMode();
    }

    boolean isRefreshingProposals() {
        return partitionRefreshOrigin != null;
    }

    private void refreshPartitionProposals(
        @NotNull ITextViewer viewer,
        @NotNull PartitionRefresh refresh
    ) {
        if (pendingPartitionRefresh != refresh) {
            return;
        }
        pendingPartitionRefresh = null;
        if (installedTextViewer != viewer
            || viewer.getTextWidget().isDisposed() || !viewer.getTextWidget().isFocusControl()
            || !refresh.matches(viewer)
        ) {
            return;
        }
        hide();
        partitionRefreshOrigin = refresh.origin();
        try {
            showPossibleCompletions();
        } finally {
            if (!isProposalPopupActive()) {
                partitionRefreshOrigin = null;
            }
        }
    }

    public void setSorter(SQLCompletionSorterUI sorter) {
        this.sorter = sorter;
        super.setSorter(sorter);
    }

    @Override
    @NotNull
    protected AutoAssistListener createAutoAssistListener() {
        return new SQLAutoAssistListener();
    }

    private class SQLAutoAssistListener extends AutoAssistListener {
        @Override
        protected void showAssist(int showStyle) {
            if (showStyle == 1 && !(SQLEditorUtils.isSQLSyntaxParserApplied(editor.getEditorInput())
                && editor.getActivePreferenceStore().getBoolean(SQLPreferenceConstants.ENABLE_AUTO_ACTIVATION))
            ) {
                return;
            }
            SQLCompletionProcessor.setSimpleMode(true);
            try {
                super.showAssist(showStyle);
            } finally {
                SQLCompletionProcessor.setSimpleMode(false);
            }
        }
    }

    @Override
    public String showContextInformation() {
        SQLCompletionProcessor.setLookupTemplates(true);
        try {
            return super.showPossibleCompletions();
        } finally {
            SQLCompletionProcessor.setLookupTemplates(false);
        }
    }
}
