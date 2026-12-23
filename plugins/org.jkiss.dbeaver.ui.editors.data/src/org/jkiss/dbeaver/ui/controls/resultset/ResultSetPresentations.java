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
package org.jkiss.dbeaver.ui.controls.resultset;

import org.eclipse.jface.dialogs.IDialogSettings;
import org.eclipse.jface.viewers.ISelectionProvider;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Listener;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.model.data.resultset.ResultSetPresentationLayout;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.resultset.internal.ResultSetMessages;
import org.jkiss.utils.CommonUtils;

import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Owns the controls for a single result. Only the focused presentation handles commands. */
final class ResultSetPresentations {
    private static final Log log = Log.getLog(ResultSetPresentations.class);

    private final ResultSetViewer viewer;
    private final Composite parent;
    private final IDialogSettings settings;
    private final String layoutKey;
    private final PresentationSplitLayout layout;
    // The null key is reserved for an empty, error or statistics presentation.
    private final Map<String, Pane> panes = new LinkedHashMap<>();
    private volatile List<IResultSetPresentation> instances = List.of();
    private volatile List<IResultSetPresentation> visibleInstances = List.of();
    private boolean changing;

    ResultSetPresentations(@NotNull ResultSetViewer viewer, @NotNull Composite parent, @NotNull IDialogSettings settings) {
        this.viewer = viewer;
        this.parent = parent;
        this.settings = settings;
        // Embedded viewers (e.g. grouping and references) should not inherit the SQL editor's splits.
        this.layoutKey = "splitLayout." + viewer.getContainer().getClass().getName();
        this.layout = new PresentationSplitLayout(parent, id -> {
            Pane pane = panes.get(id);
            return pane == null ? null : pane.host;
        }, this::remember);
        parent.setLayout(layout);
    }

    @NotNull
    List<IResultSetPresentation> instances() {
        return instances;
    }

    @NotNull
    List<IResultSetPresentation> visibleInstances() {
        return visibleInstances;
    }

    boolean supportsRecordMode() {
        return panes.values().stream().anyMatch(Pane::supportsRecordMode);
    }

    boolean activateForRecordMode() {
        Pane fallback = null;
        for (var pane : panes.values()) {
            if (!pane.supportsRecordMode()) {
                continue;
            }
            if (pane.presentation == viewer.getActivePresentation()) {
                return true;
            }
            if (fallback == null) {
                fallback = pane;
            }
        }
        if (fallback == null) {
            return false;
        }
        viewer.activatePresentation(fallback);
        fallback.content.setFocus();
        return true;
    }

    void updateRecordMode() {
        boolean recordMode = viewer.isRecordMode() && supportsRecordMode();
        for (var pane : panes.values()) {
            pane.showRecordMessage(recordMode);
        }
        // Editors apply column visibility to the shared model before other panes render it.
        visibleInstances = panes.values().stream()
            .filter(pane -> !recordMode || pane.supportsRecordMode())
            .map(Pane::presentation)
            .sorted(Comparator.comparing(presentation -> !(presentation instanceof IResultSetEditor)))
            .toList();
    }

    boolean isOpen(@NotNull ResultSetPresentationDescriptor descriptor) {
        return panes.containsKey(descriptor.getId());
    }

    boolean focus(@NotNull ResultSetPresentationDescriptor descriptor) {
        Pane pane = panes.get(descriptor.getId());
        return visibleInstances.contains(pane.presentation) && pane.content.setFocus();
    }

    @Nullable
    ResultSetPresentationLayout getLayout() {
        return layout.getRoot();
    }

    @Nullable
    Pane panelOwner(@NotNull Pane focused, @Nullable Pane previous) {
        if (focused.supportsPanels()) {
            return focused;
        }
        if (previous != null && panes.containsValue(previous)) {
            return previous;
        }
        return panes.values().stream().filter(Pane::supportsPanels).findFirst().orElse(null);
    }

    private void remember() {
        var root = layout.getRoot();
        settings.put(layoutKey, root == null || root.id() != null ? "" : JSONUtils.GSON.toJson(root));
    }

    @Nullable
    private ResultSetPresentationLayout readLayout() {
        String saved = settings.get(layoutKey);
        if (!CommonUtils.isEmpty(saved)) {
            try {
                return JSONUtils.GSON.fromJson(saved, ResultSetPresentationLayout.class);
            } catch (RuntimeException e) {
                log.warn("Cannot restore result presentation layout", e);
            }
        }
        return null;
    }

    void showSpecial(@NotNull IResultSetPresentation presentation) {
        install(null, Collections.singletonMap(null, createPane(null, presentation, false)));
    }

    boolean canReuseAll() {
        return panes.values().stream().allMatch(pane ->
            pane.descriptor != null && pane.descriptor.getPresentationType().isPersistent());
    }

    void restore(@NotNull ResultSetPresentationDescriptor fallback, boolean allowSplit, boolean metadataChanged) {
        var root = layout.getRoot();
        if (allowSplit && root == null) {
            root = readLayout();
        }
        if (allowSplit && root != null && root.id() == null) {
            Map<String, Pane> restored = new LinkedHashMap<>();
            for (var descriptor : viewer.getAvailablePresentations()) {
                if (root.contains(descriptor.getId())) {
                    var pane = restorePane(descriptor, metadataChanged);
                    if (pane != null) {
                        restored.put(descriptor.getId(), pane);
                    }
                }
            }
            root = root.retain(new HashSet<>(restored.keySet())::remove);
            if (root != null) {
                install(root, restored);
                return;
            }
        }
        var pane = restorePane(fallback, metadataChanged);
        if (pane != null) {
            install(new ResultSetPresentationLayout(fallback.getId()), Collections.singletonMap(fallback.getId(), pane));
        } else {
            viewer.showEmptyPresentation();
        }
    }

    @Nullable
    private Pane restorePane(@NotNull ResultSetPresentationDescriptor descriptor, boolean metadataChanged) {
        // Transformers can bind to specific columns when their controls are created.
        if (isOpen(descriptor) && (!metadataChanged || descriptor.getPresentationType().isPersistent())) {
            return panes.get(descriptor.getId());
        }
        return open(descriptor, false);
    }

    boolean change(@NotNull ResultSetPresentationLayout next, @NotNull ResultSetPresentationDescriptor descriptor) {
        if (next.equals(layout.getRoot()) || changing) {
            return false;
        }
        // A resize can close the spreadsheet inline editor. Flush its value into the shared model first.
        for (var presentation : instances) {
            if (presentation.isDirty()) {
                presentation.applyChanges();
            }
        }
        var nextPanes = new LinkedHashMap<>(panes);
        nextPanes.keySet().removeIf(id -> id == null || !next.contains(id));
        if (next.contains(descriptor.getId()) && !isOpen(descriptor)) {
            var pane = open(descriptor, true);
            if (pane == null) {
                return false;
            }
            nextPanes.put(descriptor.getId(), pane);
        }
        int visibleColumns = viewer.getModel().getVisibleAttributeCount();
        install(next, nextPanes);
        if (viewer.getModel().getVisibleAttributeCount() != visibleColumns) {
            // Disposing the grid restores columns hidden by its temporary column filter.
            viewer.refreshPresentations(true, false, true);
        }
        remember();
        return true;
    }

    @Nullable
    private Pane open(@NotNull ResultSetPresentationDescriptor descriptor, boolean refresh) {
        try {
            var presentation = descriptor.createInstance();
            if (!presentation.canShowPresentation(viewer)) {
                return null;
            }
            return createPane(descriptor, presentation, refresh);
        } catch (Throwable e) {
            DBWorkbench.getPlatformUI().showError(ResultSetMessages.error_activate_presentation_title,
                NLS.bind(ResultSetMessages.error_instantiate_presentation, descriptor.getLabel()), e);
            return null;
        }
    }

    @NotNull
    private Pane createPane(
        @Nullable ResultSetPresentationDescriptor descriptor,
        @NotNull IResultSetPresentation presentation,
        boolean refresh
    ) {
        Composite host = UIUtils.createPlaceholder(parent, 1);
        Composite content = host;
        Label message = null;
        if (descriptor != null && !descriptor.supportsRecordMode()) {
            // Hide the whole presentation, including any controls a browser adds while loading.
            content = UIUtils.createPlaceholder(host, 1);
            content.setLayoutData(new GridData(GridData.FILL_BOTH));
            message = new Label(host, SWT.WRAP | SWT.CENTER);
            message.setText(NLS.bind(ResultSetMessages.presentation_record_unsupported, descriptor.getLabel()));
            message.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, true));
            UIUtils.setControlVisible(message, false);
        }
        var pane = new Pane(descriptor, presentation, host, content, message);
        try {
            presentation.createPresentation(viewer, content);
            Control control = presentation.getControl();
            if (descriptor != null && (control == null || control.isDisposed())) {
                throw new IllegalStateException("No control for presentation " + descriptor.getId());
            }
            if (refresh && (message == null || !viewer.isRecordMode())) {
                // Initialize controls that measure their viewport before removing any previous pane.
                host.setBounds(parent.getClientArea());
                host.layout(true, true);
                presentation.refreshData(true, false, false);
            }
            if (presentation instanceof ISelectionProvider provider) {
                provider.addSelectionChangedListener(event -> {
                    if (viewer.getActivePresentation() == presentation) {
                        viewer.fireResultSetSelectionChange(event);
                    }
                });
            }
            // Activate also reaches the content composite when a nested control gets focus.
            Listener activate = event -> {
                if (!changing && visibleInstances.contains(presentation) && viewer.getActivePresentation() != presentation) {
                    viewer.activatePresentation(pane);
                }
            };
            content.addListener(SWT.Activate, activate);
            if (control != null) {
                control.addListener(SWT.FocusIn, activate);
            }
            return pane;
        } catch (Throwable e) {
            pane.dispose();
            throw e;
        }
    }

    private void install(@Nullable ResultSetPresentationLayout next, @NotNull Map<String, Pane> nextPanes) {
        boolean hadFocus = UIUtils.isParent(parent, parent.getDisplay().getFocusControl());
        var previous = viewer.getActivePresentation();
        changing = true;
        parent.setRedraw(false);
        try {
            Pane preferred = null;
            for (var entry : panes.entrySet()) {
                var old = entry.getValue();
                var replacement = nextPanes.get(entry.getKey());
                if (old.presentation == previous) {
                    preferred = replacement;
                }
                if (replacement != old) {
                    old.dispose();
                }
            }
            panes.clear();
            panes.putAll(nextPanes);
            instances = panes.values().stream().map(Pane::presentation).toList();
            updateRecordMode();
            layout.setRoot(next);
            Pane selected = preferred != null && visibleInstances.contains(preferred.presentation) ? preferred :
                panes.values().stream().filter(pane -> pane.presentation == visibleInstances.getFirst()).findFirst().orElseThrow();
            viewer.activatePresentation(selected);
            if (hadFocus && previous != selected.presentation) {
                UIUtils.asyncExec(() -> {
                    if (!selected.host.isDisposed() && selected.presentation == viewer.getActivePresentation()) {
                        selected.content.setFocus();
                    }
                });
            }
        } finally {
            parent.setRedraw(true);
            changing = false;
        }
    }

    void dispose() {
        changing = true;
        panes.values().forEach(Pane::dispose);
        panes.clear();
        instances = List.of();
        visibleInstances = List.of();
    }

    record Pane(
        @Nullable ResultSetPresentationDescriptor descriptor,
        @NotNull IResultSetPresentation presentation,
        @NotNull Composite host,
        @NotNull Composite content,
        @Nullable Label recordMessage
    ) {
        boolean supportsRecordMode() {
            return descriptor != null && descriptor.supportsRecordMode();
        }

        void showRecordMessage(boolean show) {
            if (recordMessage != null && recordMessage.getVisible() != show) {
                UIUtils.setControlVisible(content, !show);
                UIUtils.setControlVisible(recordMessage, show);
                host.layout(true, true);
            }
        }

        boolean supportsPanels() {
            return descriptor != null && descriptor.supportsPanels();
        }

        void dispose() {
            try {
                presentation.dispose();
            } catch (RuntimeException e) {
                log.warn("Error disposing result presentation", e);
            } finally {
                host.dispose();
            }
        }
    }
}
