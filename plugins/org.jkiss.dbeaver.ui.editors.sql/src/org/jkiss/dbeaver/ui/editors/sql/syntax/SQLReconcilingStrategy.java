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

import org.eclipse.core.resources.IResource;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.QualifiedName;
import org.eclipse.core.runtime.Status;
import org.eclipse.jface.text.*;
import org.eclipse.jface.text.reconciler.DirtyRegion;
import org.eclipse.jface.text.reconciler.IReconcilingStrategy;
import org.eclipse.jface.text.reconciler.IReconcilingStrategyExtension;
import org.eclipse.jface.text.source.Annotation;
import org.eclipse.jface.text.source.IAnnotationModel;
import org.eclipse.jface.text.source.IAnnotationModelExtension;
import org.eclipse.jface.text.source.projection.ProjectionAnnotation;
import org.eclipse.jface.text.source.projection.ProjectionAnnotationModel;
import org.eclipse.swt.widgets.Display;
import org.eclipse.ui.editors.text.EditorsUI;
import org.eclipse.ui.texteditor.spelling.ISpellingProblemCollector;
import org.eclipse.ui.texteditor.spelling.SpellingAnnotation;
import org.eclipse.ui.texteditor.spelling.SpellingProblem;
import org.eclipse.ui.texteditor.spelling.SpellingService;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLBatchDelimiterElement;
import org.jkiss.dbeaver.model.sql.SQLScriptElement;
import org.jkiss.dbeaver.ui.editors.EditorUtils;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditorBase;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditorUtils;
import org.jkiss.dbeaver.ui.editors.sql.internal.SQLEditorActivator;
import org.jkiss.utils.CommonUtils;

import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class SQLReconcilingStrategy implements IReconcilingStrategy, IReconcilingStrategyExtension {
    private static final Log log = Log.getLog(SQLReconcilingStrategy.class);

    private static final QualifiedName COLLAPSED_ANNOTATIONS =
        new QualifiedName(SQLEditorActivator.PLUGIN_ID, SQLReconcilingStrategy.class.getName() + ".collapsedFoldingAnnotations");

    private final NavigableSet<SQLScriptElementImpl> cache = new TreeSet<>();
    private final Object cacheLock = new Object();
    private final Object reconcileLock = new Object();
    private final Object foldingStateLock = new Object();
    private volatile long cacheGeneration;

    /**
     * Receives incremental script reconciliation results.
     * <p>
     * Callbacks are invoked while the strategy holds its internal cache lock. Implementations must
     * return promptly and must not acquire external locks that may re-enter the strategy.
     */
    @FunctionalInterface
    public interface ReconciliationListener {
        /**
         * Reports elements observed during reconciliation. Absence is authoritative only within the invalidated range,
         * where previously tracked elements must be removed. Supplied elements are authoritative for their own coverage
         * and may include unchanged parsing context outside that range.
         * <p>
         * The supplied elements are owned by the strategy and must not be modified or retained.
         *
         * @param invalidatedOffset         start of the range where previously tracked elements must be invalidated
         * @param invalidatedLength         length of the invalidated range
         * @param observedElements          elements observed by the reconciliation pass
         * @param documentModificationStamp document modification stamp associated with the result
         */
        void onReconciliation(
            int invalidatedOffset,
            int invalidatedLength,
            @NotNull List<SQLScriptElement> observedElements,
            long documentModificationStamp
        );
    }

    private final Set<ReconciliationListener> reconciliationListeners =
        Collections.synchronizedSet(new HashSet<>());

    private final SQLEditorBase editor;

    @Nullable
    private volatile IDocument document;
    private IProgressMonitor monitor;

    // Spelling
    private SpellingService spellingService;
    private SQLSpellingContext spellingContext;
    private volatile boolean initialized;
    private boolean initialReconcileInProgress;
    private int initialReconcileGeneration;
    private boolean pendingDataSourceChange;
    private boolean pendingReconcileRequest;
    private volatile boolean disposed;
    private volatile long reconcileJobGeneration;
    @Nullable
    private AbstractJob scheduledReconcileJob;
    private volatile boolean cacheInitialized;
    private volatile boolean foldingStateInvalidated;
    private long foldingStateVersion;
    @Nullable
    private IResource foldingStateInvalidatedResource;

    public SQLReconcilingStrategy(SQLEditorBase editor) {
        this.editor = editor;
    }

    public void addReconciliationListener(@NotNull ReconciliationListener listener) {
        this.reconciliationListeners.add(listener);
    }

    public void removeReconciliationListener(@NotNull ReconciliationListener listener) {
        this.reconciliationListeners.remove(listener);
    }

    private void notifyReconciliationListeners(
        int offset,
        int length,
        @NotNull List<SQLScriptElement> elements,
        long documentModificationStamp
    ) {
        ReconciliationListener[] listeners = this.reconciliationListeners.toArray(ReconciliationListener[]::new);
        for (ReconciliationListener listener : listeners) {
            listener.onReconciliation(offset, length, elements, documentModificationStamp);
        }
    }

    protected IAnnotationModel getAnnotationModel() {
        return editor.getAnnotationModel();
    }

    private boolean isSpellingEnabled() {
        return EditorsUI.getPreferenceStore().getBoolean("spellingEnabled");
    }

    @Override
    public void setDocument(IDocument document) {
        AbstractJob jobToCancel;
        synchronized (cacheLock) {
            reconcileJobGeneration++;
            jobToCancel = scheduledReconcileJob;
            scheduledReconcileJob = null;
            pendingReconcileRequest = false;
            pendingDataSourceChange = false;
            // A new reconciler reuses this strategy. Its cache is cleared below, so remove
            // annotations tracked by the previous reconciliation before they become orphaned.
            ProjectionAnnotationModel model = editor.getProjectionAnnotationModel();
            if (model != null) {
                model.removeAllAnnotations();
            }
            this.document = document;
            this.initialized = false;
            this.initialReconcileGeneration++;
            this.initialReconcileInProgress = false;
            this.cache.clear();
            this.cacheInitialized = false;
            this.cacheGeneration++;
        }
        if (jobToCancel != null) {
            jobToCancel.cancel();
        }

        spellingService = EditorsUI.getSpellingService();
        if (spellingService.getActiveSpellingEngineDescriptor(editor.getViewerConfiguration().getPreferenceStore()) != null) {
            this.spellingContext = new SQLSpellingContext(editor);
            this.spellingContext.setContentType(SQLEditorUtils.getSQLContentType());
        }
    }

    @Override
    public void setProgressMonitor(IProgressMonitor monitor) {
        this.monitor = monitor;
    }

    @Override
    public void reconcile(DirtyRegion dirtyRegion, IRegion subRegion) {
        if (DirtyRegion.INSERT.equals(dirtyRegion.getType())) {
            reconcile(subRegion.getOffset(), subRegion.getLength(), false);
        } else {
            reconcile(subRegion.getOffset(), 0, false);
        }
    }

    @Override
    public void reconcile(IRegion partition) {
        IDocument currentDocument = this.document;
        if (currentDocument != null) {
            reconcile(0, currentDocument.getLength(), false);
        }
    }

    @Override
    public void initialReconcile() {
        initialReconcileInternal(false, null);
    }

    public void dispose() {
        disposed = true;
        AbstractJob jobToCancel;
        synchronized (cacheLock) {
            cacheGeneration++;
            reconcileJobGeneration++;
            document = null;
            initialized = false;
            initialReconcileGeneration++;
            initialReconcileInProgress = false;
            pendingReconcileRequest = false;
            pendingDataSourceChange = false;
            cache.clear();
            cacheInitialized = false;
            jobToCancel = scheduledReconcileJob;
            scheduledReconcileJob = null;
        }
        if (jobToCancel != null) {
            jobToCancel.cancel();
        }
    }

    private void initialReconcileInternal(
        boolean requestedByDataSourceChange,
        @Nullable IProgressMonitor runMonitor
    ) {
        if (requestedByDataSourceChange && runMonitor == null && Display.getCurrent() != null) {
            scheduleDataSourceChangeReconcile();
            return;
        }
        int initialGeneration;
        boolean scheduleFullReconcile = false;
        synchronized (cacheLock) {
            if (disposed) {
                return;
            }
            if (initialized) {
                scheduleFullReconcile = requestedByDataSourceChange;
                initialGeneration = 0;
            } else if (initialReconcileInProgress) {
                if (requestedByDataSourceChange) {
                    pendingDataSourceChange = true;
                }
                return;
            } else {
                initialReconcileInProgress = true;
                initialGeneration = ++initialReconcileGeneration;
            }
        }
        if (initialGeneration == 0) {
            if (scheduleFullReconcile) {
                scheduleFullReconcile(runMonitor);
            }
            return;
        }
        try {
            IDocument currentDocument = this.document;
            if (currentDocument != null && !disposed) {
                reconcileInternal(0, currentDocument.getLength(), true, runMonitor);
            }
        } finally {
            boolean runPendingFullReconcile = false;
            boolean retryInitialReconcile = false;
            synchronized (cacheLock) {
                if (initialReconcileGeneration == initialGeneration) {
                    initialReconcileInProgress = false;
                }
                if (pendingDataSourceChange && document != null && !disposed) {
                    pendingDataSourceChange = false;
                    if (initialized) {
                        runPendingFullReconcile = true;
                    } else {
                        retryInitialReconcile = true;
                    }
                }
            }
            if (runPendingFullReconcile) {
                scheduleFullReconcile(runMonitor);
            } else if (retryInitialReconcile) {
                initialReconcileInternal(true, runMonitor);
            }
        }
    }

    private void scheduleDataSourceChangeReconcile() {
        scheduleReconcileJob(monitor -> initialReconcileInternal(true, monitor));
    }

    private void scheduleFullReconcile(@Nullable IProgressMonitor backgroundMonitor) {
        IDocument currentDocument = this.document;
        if (currentDocument == null || disposed) {
            return;
        }
        if (backgroundMonitor != null || Display.getCurrent() == null) {
            reconcileInternal(0, currentDocument.getLength(), true, backgroundMonitor);
            return;
        }
        scheduleReconcileJob(monitor -> {
            IDocument doc = this.document;
            if (doc != null && !disposed) {
                reconcileInternal(0, doc.getLength(), true, monitor);
            }
        });
    }

    private void scheduleReconcileJob(@NotNull Consumer<IProgressMonitor> work) {
        AbstractJob jobToSchedule;
        long jobGeneration;
        synchronized (cacheLock) {
            if (disposed) {
                return;
            }
            if (scheduledReconcileJob != null) {
                pendingReconcileRequest = true;
                return;
            }
            jobGeneration = reconcileJobGeneration;
            AbstractJob job = new AbstractJob("SQL folding reconciliation") {
                @NotNull
                @Override
                protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                    IProgressMonitor progressMonitor = monitor.getNestedMonitor();
                    try {
                        if (!disposed
                            && jobGeneration == reconcileJobGeneration
                            && !progressMonitor.isCanceled()) {
                            work.accept(progressMonitor);
                        }
                    } finally {
                        boolean reschedule;
                        synchronized (cacheLock) {
                            if (scheduledReconcileJob == this) {
                                scheduledReconcileJob = null;
                            }
                            reschedule = pendingReconcileRequest
                                && jobGeneration == reconcileJobGeneration
                                && !disposed
                                && document != null;
                            if (reschedule) {
                                pendingReconcileRequest = false;
                            }
                        }
                        if (reschedule) {
                            scheduleDataSourceChangeReconcile();
                        }
                    }
                    return Status.OK_STATUS;
                }
            };
            job.setSystem(true);
            scheduledReconcileJob = job;
            jobToSchedule = job;
        }
        jobToSchedule.schedule();
    }

    private Set<Integer> getSavedCollapsedAnnotationsOffsets() {
        IResource resource = getResource();
        if (resource == null) {
            return Collections.emptySet();
        }
        String data;
        try {
            data = resource.getPersistentProperty(COLLAPSED_ANNOTATIONS);
        } catch (CoreException e) {
            log.warn("Core Exception caught while reading saved collapsed folding positions: " + e.getMessage());
            return Collections.emptySet();
        }
        if (data == null) {
            return Collections.emptySet();
        }

        Set<Integer> collapsedPositionsOffsets = new HashSet<>();
        String[] offsets = data.split(";");
        for (String offset : offsets) {
            int offsetValue = CommonUtils.toInt(offset, -1);
            if (offsetValue == -1) {
                log.warn("Illegal offset parsed while reading saved collapsed annotation offsets. offset=" + offset);
                continue;
            }
            collapsedPositionsOffsets.add(offsetValue);
        }

        return collapsedPositionsOffsets;
    }

    public void onLargeDocumentEdited() {
        if (foldingStateInvalidated) {
            return;
        }
        IResource resource = getResource();
        synchronized (foldingStateLock) {
            if (!foldingStateInvalidated) {
                foldingStateInvalidated = true;
                foldingStateInvalidatedResource = resource;
                foldingStateVersion++;
            }
        }
    }

    public void onLargeDocumentModeChanged() {
        ProjectionAnnotationModel model = editor.getProjectionAnnotationModel();
        synchronized (cacheLock) {
            if (model != null) {
                model.removeAllAnnotations();
            }
            cache.clear();
            cacheInitialized = false;
            cacheGeneration++;
        }
    }

    public void resetLargeDocumentState() {
        IResource invalidatedResource;
        boolean invalidated;
        long version;
        synchronized (foldingStateLock) {
            invalidated = foldingStateInvalidated;
            invalidatedResource = foldingStateInvalidatedResource;
            version = foldingStateVersion;
        }
        if (!invalidated) {
            return;
        }
        if (invalidatedResource != null && !setPersistedCollapsedAnnotations(invalidatedResource, null)) {
            // Keep the invalidation pending so a later save/reset can retry clearing the stale property.
            return;
        }
        synchronized (foldingStateLock) {
            if (foldingStateInvalidated && foldingStateVersion == version) {
                foldingStateInvalidated = false;
                foldingStateInvalidatedResource = null;
                foldingStateVersion++;
            }
        }
    }

    //format: "offset_1;offset_2;...offset_n"
    public void saveState() {
        IResource resource = getResource();
        if (resource == null) {
            return;
        }
        if (!SQLEditorUtils.isSQLSyntaxParserApplied(editor)) {
            // Folding is not available for this document (for instance a large script), so there is no
            // folded state to save. Preserve the previously persisted state only if the document was not
            // edited in large-document mode; otherwise those offsets are stale.
            if (foldingStateInvalidated) {
                clearInvalidatedPersistedFoldingState(resource);
            }
            return;
        }

        ProjectionAnnotationModel annotationModel = editor.getProjectionAnnotationModel();
        String value = null;
        boolean haveState = false;
        long savedVersion;
        synchronized (foldingStateLock) {
            savedVersion = foldingStateVersion;
        }
        synchronized (cacheLock) {
            if (cacheInitialized && annotationModel != null) {
                StringJoiner stringJoiner = new StringJoiner(";");
                for (SQLScriptElementImpl position : cache) {
                    ProjectionAnnotation annotation = position.getAnnotation();
                    if (annotation != null && annotation.isCollapsed()) {
                        stringJoiner.add(Integer.toString(position.getOffset()));
                    }
                }
                value = stringJoiner.length() == 0 ? null : stringJoiner.toString();
                haveState = true;
            }
        }
        if (!haveState) {
            // The cache has not been rebuilt since the document/viewer was reconfigured.
            // Preserve the previously persisted state instead of overwriting it with an empty cache,
            // unless a large-document edit invalidated it.
            if (foldingStateInvalidated) {
                clearInvalidatedPersistedFoldingState(resource);
            }
            return;
        }
        if (!setPersistedCollapsedAnnotations(resource, value)) {
            return;
        }
        synchronized (foldingStateLock) {
            if (foldingStateVersion == savedVersion) {
                if (foldingStateInvalidated) {
                    foldingStateVersion++;
                }
                foldingStateInvalidated = false;
                foldingStateInvalidatedResource = null;
            }
        }
    }

    private boolean clearInvalidatedPersistedFoldingState(@Nullable IResource fallbackResource) {
        IResource resource;
        boolean invalidated;
        long version;
        synchronized (foldingStateLock) {
            invalidated = foldingStateInvalidated;
            resource = foldingStateInvalidatedResource != null ? foldingStateInvalidatedResource : fallbackResource;
            version = foldingStateVersion;
        }
        if (!invalidated) {
            return true;
        }
        if (resource != null && !setPersistedCollapsedAnnotations(resource, null)) {
            return false;
        }
        synchronized (foldingStateLock) {
            if (foldingStateInvalidated && foldingStateVersion == version) {
                foldingStateInvalidated = false;
                foldingStateInvalidatedResource = null;
                foldingStateVersion++;
            }
        }
        return true;
    }

    private boolean setPersistedCollapsedAnnotations(@NotNull IResource resource, @Nullable String value) {
        try {
            resource.setPersistentProperty(COLLAPSED_ANNOTATIONS, value);
            return true;
        } catch (CoreException e) {
            log.warn("Core Exception caught while persisting saved collapsed folding positions", e);
            return false;
        }
    }

    @Nullable
    private IResource getResource() {
        return EditorUtils.getFileFromInput(editor.getEditorInput());
    }

    public void onDataSourceChange() {
        if (this.document == null) {
            return;
        }
        initialReconcileInternal(true, null);
    }

    private void reconcile(int damagedRegionOffset, int damagedRegionLength, boolean restoreCollapsedAnnotations) {
        reconcileInternal(damagedRegionOffset, damagedRegionLength, restoreCollapsedAnnotations, null);
    }

    private ReconcileOutcome reconcileInternal(
        int damagedRegionOffset,
        int damagedRegionLength,
        boolean restoreCollapsedAnnotations
    ) {
        return reconcileInternal(damagedRegionOffset, damagedRegionLength, restoreCollapsedAnnotations, null);
    }

    private ReconcileOutcome reconcileInternal(
        int damagedRegionOffset,
        int damagedRegionLength,
        boolean restoreCollapsedAnnotations,
        @Nullable IProgressMonitor runMonitor
    ) {
        if (disposed) {
            return ReconcileOutcome.NOT_COMPLETED;
        }
        boolean restoreState;
        IDocument restoreDocument;
        synchronized (cacheLock) {
            restoreState = restoreCollapsedAnnotations || !initialized;
            restoreDocument = this.document;
        }
        Set<Integer> savedCollapsedAnnotationsOffsets = Collections.emptySet();
        if (restoreState && editor.isFoldingEnabled()) {
            boolean invalidated;
            synchronized (foldingStateLock) {
                invalidated = foldingStateInvalidated;
            }
            if (invalidated) {
                // The document was edited while folding was unavailable, so persisted offsets may no
                // longer point to the same script elements. Discard them instead of restoring stale state.
                clearInvalidatedPersistedFoldingState(getResource());
            } else {
                savedCollapsedAnnotationsOffsets = getSavedCollapsedAnnotationsOffsets();
            }
        }

        ReconcileOutcome outcome;
        synchronized (reconcileLock) {
            outcome = doReconcile(
                damagedRegionOffset,
                damagedRegionLength,
                savedCollapsedAnnotationsOffsets,
                restoreDocument,
                runMonitor
            );
        }
        if (outcome.spellingCheck != null) {
            performSpellingCheck(outcome.spellingCheck);
        }
        if (outcome.completed && restoreState) {
            synchronized (cacheLock) {
                if (outcome.document != null
                    && outcome.document == document
                    && outcome.generation == cacheGeneration
                    && outcome.modificationStamp == getDocumentModificationStamp(outcome.document)) {
                    initialized = true;
                }
            }
        }
        return outcome;
    }

    @NotNull
    private ReconcileOutcome doReconcile(
        int damagedRegionOffset,
        int damagedRegionLength,
        Set<Integer> savedCollapsedAnnotationsOffsets,
        @Nullable IDocument expectedDocument,
        @Nullable IProgressMonitor runMonitor
    ) {
        IProgressMonitor progressMonitor = runMonitor != null ? runMonitor : monitor;
        IDocument currentDocument = this.document;
        if (currentDocument == null || currentDocument != expectedDocument || disposed
            || progressMonitor != null && progressMonitor.isCanceled()) {
            return ReconcileOutcome.NOT_COMPLETED;
        }
        long documentModificationStamp = getDocumentModificationStamp(currentDocument);
        if (!editor.isFoldingEnabled()) {
            // Folding may be disabled at runtime after the document has grown beyond the big-document
            // threshold, so the annotation model is not necessarily cleared by the preference handler.
            ProjectionAnnotationModel model = editor.getProjectionAnnotationModel();
            long generation;
            synchronized (cacheLock) {
                boolean changed = !cache.isEmpty() || cacheInitialized;
                if (!cache.isEmpty()) {
                    if (model != null) {
                        model.removeAllAnnotations();
                    }
                    cache.clear();
                }
                this.cacheInitialized = false;
                if (changed) {
                    this.cacheGeneration++;
                }
                generation = this.cacheGeneration;
            }
            return new ReconcileOutcome(true, null, currentDocument, generation, documentModificationStamp);
        }
        ProjectionAnnotationModel model = editor.getProjectionAnnotationModel();
        if (model == null) {
            return ReconcileOutcome.NOT_COMPLETED;
        }
        SQLScriptElementImpl leftBound;
        SQLScriptElementImpl rightBound;
        long generation;
        synchronized (cacheLock) {
            this.cacheInitialized = false;
            leftBound = cache.lower(new SQLScriptElementImpl(damagedRegionOffset, damagedRegionLength));
            if (leftBound != null) {
                leftBound = cache.lower(leftBound);
            }
            rightBound = cache.ceiling(new SQLScriptElementImpl(damagedRegionOffset + damagedRegionLength, 0));
            generation = cacheGeneration;
        }

        final int invalidatedRegionOffset = damagedRegionOffset;
        int regionOffset;
        if (leftBound == null) {
            regionOffset = 0;
        } else {
            regionOffset = leftBound.getOffset() + leftBound.getLength();
        }
        int regionLength;
        if (rightBound == null) {
            regionLength = currentDocument.getLength();
        } else {
            regionLength = rightBound.getOffset() + rightBound.getLength() - regionOffset;
        }

        List<SQLScriptElement> parsedQueries = extractQueries(regionOffset, regionLength);
        if (parsedQueries == null || progressMonitor != null && progressMonitor.isCanceled()) {
            return ReconcileOutcome.NOT_COMPLETED;
        }

        if (rightBound != null && !parsedQueries.isEmpty()) {
            SQLScriptElement rightmostParsedQuery = parsedQueries.get(parsedQueries.size() - 1);
            if (!rightBound.equals(getExpandedScriptElement(rightmostParsedQuery, currentDocument))) {
                parsedQueries = extractQueries(regionOffset, currentDocument.getLength());
                if (parsedQueries == null || progressMonitor != null && progressMonitor.isCanceled()) {
                    return ReconcileOutcome.NOT_COMPLETED;
                }
                rightBound = null;
            }
        }
        if (isReconcileStale(generation, currentDocument, documentModificationStamp)) {
            return ReconcileOutcome.NOT_COMPLETED;
        }
        final int notificationRegionEnd = rightBound == null ? currentDocument.getLength() : rightBound.getOffset() + rightBound.getLength();
        final int invalidatedRegionLength = notificationRegionEnd - invalidatedRegionOffset;

        synchronized (cacheLock) {
            if (isReconcileStale(generation, currentDocument, documentModificationStamp)
                || progressMonitor != null && progressMonitor.isCanceled()) {
                return ReconcileOutcome.NOT_COMPLETED;
            }
            Collection<SQLScriptElementImpl> cachedQueries;
            if (leftBound == null && rightBound == null) {
                cachedQueries = Collections.unmodifiableNavigableSet(cache);
            } else if (leftBound == null) {
                cachedQueries = Collections.unmodifiableNavigableSet(cache.headSet(rightBound, true));
            } else if (rightBound == null) {
                cachedQueries = Collections.unmodifiableNavigableSet(cache.tailSet(leftBound, false));
            } else {
                cachedQueries = Collections.unmodifiableNavigableSet(cache.subSet(leftBound, false, rightBound, true));
            }

            Collection<SQLScriptElementImpl> parsedElements = parsedQueries.stream()
                .filter(element -> deservesFolding(element, currentDocument))
                .map(element -> getExpandedScriptElement(element, currentDocument))
                .collect(Collectors.toSet());
            Map<Annotation, SQLScriptElementImpl> additions = new HashMap<>();
            for (SQLScriptElementImpl element : parsedElements) {
                if (!cachedQueries.contains(element)) {
                    ProjectionAnnotation annotation = new ProjectionAnnotation();
                    element.setAnnotation(annotation);
                    additions.put(annotation, element);
                    if (savedCollapsedAnnotationsOffsets.contains(element.getOffset())) {
                        annotation.markCollapsed();
                    }
                }
            }
            Collection<SQLScriptElementImpl> deletedPositions = cachedQueries.stream()
                .filter(element -> !parsedElements.contains(element))
                .toList();
            Annotation[] deletions = deletedPositions.stream()
                .map(SQLScriptElementImpl::getAnnotation)
                .toArray(Annotation[]::new);
            if (isReconcileStale(generation, currentDocument, documentModificationStamp)
                || progressMonitor != null && progressMonitor.isCanceled()) {
                return ReconcileOutcome.NOT_COMPLETED;
            }
            this.notifyReconciliationListeners(
                invalidatedRegionOffset,
                invalidatedRegionLength,
                parsedQueries,
                documentModificationStamp
            );
            if (isReconcileStale(generation, currentDocument, documentModificationStamp)
                || progressMonitor != null && progressMonitor.isCanceled()) {
                return ReconcileOutcome.NOT_COMPLETED;
            }
            model.modifyAnnotations(deletions, additions, null);
            cache.removeAll(deletedPositions);
            cache.addAll(additions.values());
            this.cacheInitialized = true;
        }

        SpellingCheck spellingCheck = isSpellingEnabled() && spellingContext != null
            ? new SpellingCheck(regionOffset, regionLength, currentDocument, generation, documentModificationStamp, progressMonitor)
            : null;
        return new ReconcileOutcome(true, spellingCheck, currentDocument, generation, documentModificationStamp);
    }

    private void performSpellingCheck(@NotNull SpellingCheck spellingCheck) {
        if (spellingService == null || spellingContext == null
            || !isSpellingCheckValid(spellingCheck.document, spellingCheck.generation, spellingCheck.modificationStamp)) {
            return;
        }
        IProgressMonitor spellingMonitor = spellingCheck.monitor != null ? spellingCheck.monitor : monitor;
        if (spellingMonitor != null && spellingMonitor.isCanceled()) {
            return;
        }
        IRegion[] regions = new IRegion[] {
            new Region(spellingCheck.offset, spellingCheck.length)
        };
        ISpellingProblemCollector spellingProblemCollector = new SpellingProblemCollector(
            getAnnotationModel(),
            spellingCheck.offset,
            spellingCheck.length,
            spellingCheck.document,
            spellingCheck.generation,
            spellingCheck.modificationStamp
        );

        spellingService.check(spellingCheck.document, regions, spellingContext, spellingProblemCollector, spellingMonitor);
    }

    private boolean isSpellingCheckValid(
        @Nullable IDocument checkDocument,
        long generation,
        long modificationStamp
    ) {
        if (disposed || checkDocument == null || checkDocument != document || generation != cacheGeneration) {
            return false;
        }
        return modificationStamp == IDocumentExtension4.UNKNOWN_MODIFICATION_STAMP
            || getDocumentModificationStamp(checkDocument) == modificationStamp;
    }

    private static long getDocumentModificationStamp(@NotNull IDocument document) {
        return document instanceof IDocumentExtension4 documentExtension
            ? documentExtension.getModificationStamp()
            : IDocumentExtension4.UNKNOWN_MODIFICATION_STAMP;
    }

    private boolean isReconcileStale(long generation, @NotNull IDocument currentDocument, long expectedStamp) {
        if (disposed || generation != cacheGeneration || currentDocument != document) {
            return true;
        }
        return expectedStamp != IDocumentExtension4.UNKNOWN_MODIFICATION_STAMP
            && getDocumentModificationStamp(currentDocument) != expectedStamp;
    }

    @Nullable
    private List<SQLScriptElement> extractQueries(int offset, int length) {
        return editor.extractScriptQueries(
            offset,
            length,
            false,
            true,
            false,
            true
        );
    }

    private boolean deservesFolding(SQLScriptElement element, @NotNull IDocument document) {
        if (element instanceof SQLBatchDelimiterElement) {
            return false;
        }
        int numberOfLines = getNumberOfLines(element, document);
        if (numberOfLines == 1) {
            return false;
        }
        if (element.getOffset() + element.getLength() != document.getLength()
            && expandQueryLength(element, document) == element.getLength()) {
            return numberOfLines > 2;
        }
        return true;
    }

    private int getNumberOfLines(SQLScriptElement element, @NotNull IDocument document) {
        try {
            return document.getLineOfOffset(element.getOffset() + element.getLength()) - document.getLineOfOffset(element.getOffset()) + 1;
        } catch (BadLocationException e) {
            throw new SQLReconcilingStrategyException(e);
        }
    }

    //expands query to the end of the line if there are only whitespaces after it. Returns desired length.
    private int expandQueryLength(SQLScriptElement element, @NotNull IDocument document) { //todo simplify
        int position = element.getOffset() + element.getLength();
        while (position < document.getLength()) {
            char c = unsafeGetChar(document, position);
            if (c == '\n') {
                if (position + 1 < document.getLength()) {
                    position++;
                    break;
                }
            }
            if (Character.isWhitespace(c)) {
                position++;
            } else {
                return element.getLength();
            }
        }
        return position - element.getOffset();
    }

    @NotNull
    private SQLScriptElementImpl getExpandedScriptElement(@NotNull SQLScriptElement element, @NotNull IDocument document) {
        return new SQLScriptElementImpl(element.getOffset(), expandQueryLength(element, document));
    }

    private char unsafeGetChar(@NotNull IDocument document, int index) {
        try {
            return document.getChar(index);
        } catch (BadLocationException e) {
            throw new SQLReconcilingStrategyException(e);
        }
    }

    private record SpellingCheck(
        int offset,
        int length,
        IDocument document,
        long generation,
        long modificationStamp,
        @Nullable IProgressMonitor monitor
    ) {
    }

    private record ReconcileOutcome(
        boolean completed,
        @Nullable SpellingCheck spellingCheck,
        @Nullable IDocument document,
        long generation,
        long modificationStamp
    ) {
        static final ReconcileOutcome NOT_COMPLETED = new ReconcileOutcome(false, null, null, -1, -1);
    }

    private static class SQLReconcilingStrategyException extends RuntimeException {
        private SQLReconcilingStrategyException(Throwable cause) {
            super(cause);
        }
    }

    private static class SQLScriptElementImpl extends Position implements SQLScriptElement, Comparable<SQLScriptElementImpl> {
        @Nullable
        private ProjectionAnnotation annotation;

        SQLScriptElementImpl(int offset, int length) {
            super(offset, length);
        }

        @Nullable
        public ProjectionAnnotation getAnnotation() {
            return annotation;
        }

        public void setAnnotation(@Nullable ProjectionAnnotation annotation) {
            this.annotation = annotation;
        }

        @Override
        public int compareTo(@NotNull SQLScriptElementImpl o) {
            int diff = getOffset() - o.getOffset();
            if (diff != 0) {
                return diff;
            }
            return getLength() - o.getLength();
        }

        @Override
        public boolean equals(Object o) {
            if (o instanceof Position p) {
                return equals(p.getOffset(), p.getLength());
            }
            if (o instanceof SQLScriptElement e) {
                return equals(e.getOffset(), e.getLength());
            }
            return false;
        }

        private boolean equals(int offset, int length) {
            return getOffset() == offset && getLength() == length;
        }

        @Override
        public int hashCode() {
            return Objects.hash(getOffset(), getLength());
        }

        @NotNull
        @Override
        public String getOriginalText() {
            return "";
        }

        @NotNull
        @Override
        public String getText() {
            return "";
        }

        @Override
        public Object getData() {
            return "";
        }

        @Override
        public void setData(Object data) {
            //do nothing
        }

        @Override
        public void reset() {
            //do nothing
        }

        @Nullable
        @Override
        public DBPDataSource getDataSource() {
            return null;
        }
    }

    /**
     * Spelling
     */
    private class SpellingProblemCollector implements ISpellingProblemCollector {

        @Nullable
        private final IAnnotationModel annotationModel;
        private Map<Annotation, Position> addedAnnotations;
        private final int regionOffset;
        private final int regionLength;
        private final Object lockObject;
        @Nullable
        private final IDocument document;
        private final long generation;
        private final long modificationStamp;

        public SpellingProblemCollector(
            @Nullable IAnnotationModel annotationModel,
            int regionOffset,
            int regionLength,
            @Nullable IDocument document,
            long generation,
            long modificationStamp
        ) {
            this.annotationModel = annotationModel;
            if (this.annotationModel instanceof ISynchronizable) {
                Object amLock = ((ISynchronizable) this.annotationModel).getLockObject();
                lockObject = Objects.requireNonNullElse(amLock, this.annotationModel);
            } else {
                lockObject = Objects.requireNonNullElse(this.annotationModel, this);
            }
            this.regionOffset = regionOffset;
            this.regionLength = regionLength;
            this.document = document;
            this.generation = generation;
            this.modificationStamp = modificationStamp;
        }

        @Override
        public void accept(SpellingProblem problem) {
            addedAnnotations.put(
                new SpellingAnnotation(problem),
                new Position(problem.getOffset(), problem.getLength())
            );
        }

        @Override
        public void beginCollecting() {
            addedAnnotations = new HashMap<>();
        }

        @Override
        public void endCollecting() {
            if (annotationModel == null) {
                return;
            }
            List<Annotation> toRemove = new ArrayList<>();

            synchronized (lockObject) {
                if (annotationModel == null) {
                    addedAnnotations = null;
                    return;
                }
                Iterator<Annotation> iter = annotationModel.getAnnotationIterator();
                while (iter.hasNext()) {
                    Annotation annotation = iter.next();
                    if (annotation instanceof SpellingAnnotation) {
                        SpellingProblem spellingProblem = ((SpellingAnnotation) annotation).getSpellingProblem();
                        int problemOffset = spellingProblem.getOffset();
                        if (problemOffset >= regionOffset && problemOffset < regionOffset + regionLength) {
                            toRemove.add(annotation);
                        }
                    }
                }
                if (document != null
                    && !SQLReconcilingStrategy.this.isSpellingCheckValid(document, generation, modificationStamp)) {
                    addedAnnotations = null;
                    return;
                }
                Annotation[] annotationsToRemove = toRemove.toArray(new Annotation[0]);

                if (annotationModel instanceof IAnnotationModelExtension) {
                    ((IAnnotationModelExtension) annotationModel).replaceAnnotations(annotationsToRemove, addedAnnotations);
                } else {
                    for (Annotation element : annotationsToRemove) {
                        annotationModel.removeAnnotation(element);
                    }
                    for (Map.Entry<Annotation, Position> entry : addedAnnotations.entrySet()) {
                        annotationModel.addAnnotation(entry.getKey(), entry.getValue());
                    }
                }
            }

            addedAnnotations = null;
        }
    }

}
