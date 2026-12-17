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

import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.IRegion;
import org.eclipse.jface.text.ITextViewer;
import org.eclipse.jface.text.ITextViewerExtension5;
import org.eclipse.jface.text.ITypedRegion;
import org.eclipse.jface.text.IViewportListener;
import org.eclipse.jface.text.Region;
import org.eclipse.jface.text.TextPresentation;
import org.eclipse.jface.text.TextUtilities;
import org.eclipse.jface.text.presentation.PresentationReconciler;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.events.ControlAdapter;
import org.eclipse.swt.events.ControlEvent;
import org.eclipse.swt.events.SelectionAdapter;
import org.eclipse.swt.events.SelectionEvent;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.ScrollBar;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.sql.parser.SQLParserPartitions;

/**
 * Presentation reconciler that can update its damagers and repairers in place without
 * uninstalling/reinstalling itself, which would reprocess the whole document on the UI thread.
 */
final class SQLEditorPresentationReconciler extends PresentationReconciler {
    private static final int MAX_VISIBLE_REFRESH_LENGTH = 64 * 1024;
    private static final int MAX_VISIBLE_REFRESH_CHUNKS = 4;
    private static final int VIEWPORT_REFRESH_DELAY_MS = 40;

    @Nullable
    private ITextViewer viewer;
    @Nullable
    private Control trackedControl;
    @Nullable
    private ScrollBar trackedHorizontalBar;
    private boolean viewportListenerInstalled;
    private boolean viewportRefreshScheduled;
    private boolean presentationSuppressed;
    private int viewportListenerGeneration;
    private final IViewportListener viewportListener = verticalOffset -> scheduleViewportRefresh();
    private final ControlAdapter viewportResizeListener = new ControlAdapter() {
        @Override
        public void controlResized(ControlEvent e) {
            scheduleViewportRefresh();
        }
    };
    private final SelectionAdapter viewportScrollListener = new SelectionAdapter() {
        @Override
        public void widgetSelected(SelectionEvent e) {
            scheduleViewportRefresh();
        }
    };

    @Override
    public void install(@NotNull ITextViewer viewer) {
        this.viewer = viewer;
        super.install(viewer);
    }

    @Override
    public void uninstall() {
        removeViewportListener(this.viewer);
        this.viewer = null;
        super.uninstall();
    }

    void runWithSuppressedPresentation(@NotNull Runnable runnable) {
        boolean previous = presentationSuppressed;
        presentationSuppressed = true;
        try {
            runnable.run();
        } finally {
            presentationSuppressed = previous;
        }
    }

    @Override
    protected TextPresentation createPresentation(IRegion damage, IDocument document) {
        if (presentationSuppressed) {
            return null;
        }
        return super.createPresentation(damage, document);
    }

    void refresh(@NotNull SQLEditorSourceViewerConfiguration configuration, boolean wholeDocument) {
        ITextViewer currentViewer = this.viewer;
        if (currentViewer == null) {
            return;
        }
        StyledText textWidget = currentViewer.getTextWidget();
        if (textWidget == null || textWidget.isDisposed()) {
            return;
        }
        IDocument document = currentViewer.getDocument();
        configuration.configurePresentationReconciler(this);
        if (document != null) {
            setDocumentToDamagers(document);
            setDocumentToRepairers(document);
        }
        if (wholeDocument) {
            removeViewportListener(currentViewer);
            refreshWholeDocument(currentViewer, document);
        } else {
            installViewportListener(currentViewer);
            refreshVisibleRegion(currentViewer, document);
        }
    }

    private void installViewportListener(@NotNull ITextViewer currentViewer) {
        if (!viewportListenerInstalled) {
            currentViewer.addViewportListener(viewportListener);
            viewportListenerInstalled = true;
            viewportListenerGeneration++;
        }
        StyledText textWidget = currentViewer.getTextWidget();
        if (textWidget != null && !textWidget.isDisposed() && trackedControl != textWidget) {
            detachViewportControlListeners();
            trackedControl = textWidget;
            textWidget.addControlListener(viewportResizeListener);
            ScrollBar horizontalBar = textWidget.getHorizontalBar();
            if (horizontalBar != null) {
                trackedHorizontalBar = horizontalBar;
                horizontalBar.addSelectionListener(viewportScrollListener);
            }
        }
    }

    private void removeViewportListener(@Nullable ITextViewer currentViewer) {
        if (viewportListenerInstalled && currentViewer != null) {
            currentViewer.removeViewportListener(viewportListener);
        }
        viewportListenerInstalled = false;
        viewportListenerGeneration++;
        viewportRefreshScheduled = false;
        detachViewportControlListeners();
    }

    private void detachViewportControlListeners() {
        Control control = trackedControl;
        if (control != null && !control.isDisposed()) {
            control.removeControlListener(viewportResizeListener);
        }
        ScrollBar horizontalBar = trackedHorizontalBar;
        if (horizontalBar != null && !horizontalBar.isDisposed()) {
            horizontalBar.removeSelectionListener(viewportScrollListener);
        }
        trackedControl = null;
        trackedHorizontalBar = null;
    }

    private void scheduleViewportRefresh() {
        if (viewportRefreshScheduled) {
            return;
        }
        ITextViewer currentViewer = this.viewer;
        if (currentViewer == null) {
            return;
        }
        StyledText textWidget = currentViewer.getTextWidget();
        if (textWidget == null || textWidget.isDisposed()) {
            return;
        }
        Display display = textWidget.getDisplay();
        if (display == null || display.isDisposed()) {
            return;
        }
        viewportRefreshScheduled = true;
        final int generation = viewportListenerGeneration;
        display.timerExec(VIEWPORT_REFRESH_DELAY_MS, () -> {
            if (generation != viewportListenerGeneration || !viewportListenerInstalled) {
                return;
            }
            viewportRefreshScheduled = false;
            ITextViewer viewerToRefresh = this.viewer;
            if (viewerToRefresh == null) {
                return;
            }
            StyledText widget = viewerToRefresh.getTextWidget();
            if (widget == null || widget.isDisposed()) {
                return;
            }
            IDocument document = viewerToRefresh.getDocument();
            if (document != null && document.getLength() > 0) {
                refreshVisibleRegion(viewerToRefresh, document);
            }
        });
    }

    private void refreshWholeDocument(@NotNull ITextViewer currentViewer, @Nullable IDocument document) {
        if (document == null || document.getLength() == 0) {
            return;
        }
        TextPresentation presentation = createPresentation(new Region(0, document.getLength()), document);
        if (presentation != null) {
            currentViewer.changeTextPresentation(presentation, false);
        }
    }

    private void refreshVisibleRegion(@NotNull ITextViewer currentViewer, @Nullable IDocument document) {
        if (document == null || document.getLength() == 0) {
            return;
        }
        IRegion visibleRegion = getVisibleModelRegion(currentViewer);
        if (visibleRegion == null || visibleRegion.getLength() == 0) {
            return;
        }
        int maxVisibleRefreshLength = MAX_VISIBLE_REFRESH_LENGTH * MAX_VISIBLE_REFRESH_CHUNKS;
        int refreshStart = visibleRegion.getOffset();
        int refreshEnd = Math.min(document.getLength(), refreshStart + maxVisibleRefreshLength);
        try {
            ITypedRegion startPartition = TextUtilities.getPartition(
                document,
                SQLParserPartitions.SQL_PARTITIONING,
                refreshStart,
                false
            );
            if (!IDocument.DEFAULT_CONTENT_TYPE.equals(startPartition.getType())
                && startPartition.getOffset() < refreshStart) {
                // Start at the partition boundary when it is close enough to avoid mis-coloring a
                // clipped string or quoted literal, but bound the backtrack to keep scans cheap.
                refreshStart = Math.max(startPartition.getOffset(), refreshStart - MAX_VISIBLE_REFRESH_LENGTH);
                refreshEnd = Math.min(
                    document.getLength(),
                    Math.max(refreshEnd, refreshStart + MAX_VISIBLE_REFRESH_LENGTH)
                );
                refreshEnd = Math.min(
                    refreshStart + MAX_VISIBLE_REFRESH_LENGTH * (MAX_VISIBLE_REFRESH_CHUNKS + 1),
                    refreshEnd
                );
            }
        } catch (BadLocationException e) {
            return;
        }
        if (refreshEnd <= refreshStart) {
            return;
        }
        // PresentationReconciler partitions the region internally, so one presentation call
        // preserves partition boundaries without extra scans. Very long single lines are capped
        // to the visible start; horizontal scrolling beyond that cap is refreshed on the next edit.
        TextPresentation presentation = createPresentation(
            new Region(refreshStart, refreshEnd - refreshStart),
            document
        );
        if (presentation != null) {
            currentViewer.changeTextPresentation(presentation, false);
        }
    }

    @Nullable
    private static IRegion getVisibleModelRegion(@NotNull ITextViewer viewer) {
        StyledText textWidget = viewer.getTextWidget();
        if (textWidget == null || textWidget.isDisposed()) {
            return null;
        }
        int topIndex = textWidget.getTopIndex();
        int clientHeight = Math.max(0, textWidget.getClientArea().height - 1);
        int bottomIndex = textWidget.getLineIndex(clientHeight);
        if (topIndex < 0 || bottomIndex < topIndex) {
            return null;
        }
        int startOffset = textWidget.getOffsetAtLine(topIndex);
        if (textWidget.getHorizontalPixel() > 0) {
            Point lineLocation = textWidget.getLocationAtOffset(startOffset);
            if (lineLocation != null) {
                int visibleClientHeight = Math.max(1, textWidget.getClientArea().height);
                int probeY = Math.min(Math.max(lineLocation.y + 1, 1), visibleClientHeight - 1);
                int horizontalStart = textWidget.getOffsetAtPoint(new Point(1, probeY));
                if (horizontalStart >= startOffset) {
                    startOffset = horizontalStart;
                }
            }
        }
        int endOffset = bottomIndex + 1 < textWidget.getLineCount()
            ? textWidget.getOffsetAtLine(bottomIndex + 1)
            : textWidget.getCharCount();
        IRegion widgetRegion = new Region(startOffset, Math.max(0, endOffset - startOffset));
        if (viewer instanceof ITextViewerExtension5 extension) {
            return extension.widgetRange2ModelRange(widgetRegion);
        }
        return widgetRegion;
    }
}
