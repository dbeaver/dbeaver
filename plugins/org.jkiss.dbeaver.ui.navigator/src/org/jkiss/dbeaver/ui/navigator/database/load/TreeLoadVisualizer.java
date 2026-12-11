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
package org.jkiss.dbeaver.ui.navigator.database.load;

import org.eclipse.core.resources.IWorkspaceRoot;
import org.eclipse.jface.viewers.AbstractTreeViewer;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.Tree;
import org.eclipse.swt.widgets.TreeItem;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.navigator.DBNNode;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.load.ILoadVisualizer;
import org.jkiss.dbeaver.ui.LoadingJob;
import org.jkiss.utils.ArrayUtils;

/**
 * TreeLoadVisualizer
 */
public class TreeLoadVisualizer implements ILoadVisualizer<Object[]> {

    public static final Object[] EMPTY_ELEMENT_ARRAY = new Object[0];

    private final DBNNode parent;
    private final TreeNodeSpecial placeHolder;
    private final AbstractTreeViewer viewer;

    public TreeLoadVisualizer(@NotNull AbstractTreeViewer viewer, @NotNull TreeNodeSpecial placeHolder, @NotNull DBNNode parent) {
        this.viewer = viewer;
        this.placeHolder = placeHolder;
        this.parent = parent;
    }

    @NotNull
    @Override
    public DBRProgressMonitor overwriteMonitor(@NotNull DBRProgressMonitor monitor) {
        return monitor;
    }

    @Override
    public boolean isCompleted() {
        return placeHolder.isDisposed() || viewer.getControl().isDisposed() || viewer.testFindItem(parent) == null;
    }

    @Override
    public void visualizeLoading() {
        viewer.refresh(placeHolder, true);
    }

    @Override
    public void completeLoading(@Nullable Object[] children) {
        final Control viewerControl = viewer.getControl();
        try {
            if (viewerControl.isDisposed()) {
                return;
            }
            viewerControl.setRedraw(false);

            if (children == null) {
                // Errors and cancellations have no result, unlike a successful empty load.
                viewer.collapseToLevel(parent, AbstractTreeViewer.ALL_LEVELS);
            }

            boolean hasChildren = !ArrayUtils.isEmpty(children) && !parent.isDisposed();
            boolean refreshInPlace = hasChildren && viewer.testFindItem(parent) instanceof TreeItem item && !item.isDisposed();
            if (refreshInPlace) {
                // Let JFace reuse the placeholder row. Removing the last child first can collapse the item on GTK.
                viewer.refresh(parent);
            }

            if (viewerControl.isDisposed()) {
                return;
            }
            removeLoadingPlaceholder();

            if (hasChildren && !refreshInPlace && !viewerControl.isDisposed()) {
                // A hidden root may not have a parent item to refresh.
                boolean isEmpty = viewerControl instanceof Tree tree && tree.getItemCount() == 0
                    || viewerControl instanceof Table table && table.getItemCount() == 0;
                if (isEmpty) {
                    viewer.setInput(viewer.getInput());
                } else {
                    viewer.refresh(parent);
                }
            }
        } finally {
            placeHolder.dispose(parent);
            if (!viewerControl.isDisposed()) {
                viewerControl.setRedraw(true);
            }
        }
    }

    private void removeLoadingPlaceholder() {
        if (viewer.testFindItem(placeHolder) instanceof TreeItem item && !item.isDisposed()) {
            TreeItem parentItem = item.getParentItem();
            if (parentItem == null || !parentItem.isDisposed() || parent instanceof IWorkspaceRoot) {
                viewer.remove(placeHolder);
            }
        }
    }

    @NotNull
    public static Object[] expandChildren(@NotNull AbstractTreeViewer viewer, @NotNull TreeLoadService service) {
        DBNNode parent = service.getParentNode();
        TreeNodeSpecial placeHolder = TreeNodeChildrenLoading.createLoadingPlaceHolder(parent);
        if (TreeNodeChildrenLoading.canBeginLoading(parent)) {
            TreeLoadVisualizer visualizer = new TreeLoadVisualizer(viewer, placeHolder, parent);
            LoadingJob.createService(service, visualizer).schedule();
            return new Object[]{placeHolder};
        }
        return EMPTY_ELEMENT_ARRAY;
    }

}
