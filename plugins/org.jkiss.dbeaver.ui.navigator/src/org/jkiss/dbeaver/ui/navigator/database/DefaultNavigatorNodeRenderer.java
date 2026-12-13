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
package org.jkiss.dbeaver.ui.navigator.database;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.*;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Tree;
import org.eclipse.swt.widgets.TreeItem;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.navigator.DBNDataSource;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseNode;
import org.jkiss.dbeaver.model.navigator.DBNNode;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.UIIcon;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.internal.UINavigatorMessages;
import org.jkiss.dbeaver.ui.navigator.INavigatorItemRenderer;
import org.jkiss.dbeaver.ui.navigator.database.load.TreeNodeFilter;

/**
 * Default node renderer.
 * Draws connection type marker next to the item name.
 * Draws filter icon in the right part of filtered nodes.
 */
public class DefaultNavigatorNodeRenderer implements INavigatorItemRenderer {

    protected static final int ELEMENT_MARGIN = 3;

    public void paintNodeDetails(DBNNode node, Tree tree, GC gc, Event event) {
        Color conColor = null;
        Object element = event.item.getData();
        if (element instanceof DBNDatabaseNode) {
            DBPDataSourceContainer ds = ((DBNDatabaseNode) element).getDataSourceContainer();
            conColor = UIUtils.getConnectionColor(ds.getConnectionConfiguration());
        }

        if (conColor != null) {
            gc.setForeground(conColor);
            if (element instanceof DBNDataSource) {
                //int boxSize = event.height - 4;

                //gc.setLineWidth(2);
                //gc.setLineStyle(SWT.LINE_SOLID);

                //            gc.fillRectangle(0, event.y + 2, textSize.x, textSize.y);
                //            gc.drawRectangle(0, event.y + 2, textSize.x - 1, textSize.y - 1);
                //gc.drawRectangle(event.x - 2, event.y + 1, event.width + 3, event.height - 2/*, event.height / 2, event.height / 2*/);
                //gc.drawLine(event.x, event.y, event.x + event.width, event.y);
                //gc.drawLine(10, event.y + event.height - 1, event.x + event.width, event.y + event.height - 1);
                //gc.drawLine(event.x, event.y + event.height - 1, event.x + event.width, event.y + event.height - 1);
            } else {
                int oldLineWidth = gc.getLineWidth();

                gc.setForeground(conColor);
                gc.setLineWidth(3);
                if (((TreeItem)event.item).getItemCount() > 0) {
                    gc.drawLine(event.x - 20, event.y - 1, event.x - 20, event.y + event.height + 1);
                } else {
                    gc.drawLine(event.x - 4, event.y - 1, event.x - 4, event.y + event.height + 1);
                }
                gc.setLineWidth(oldLineWidth);
            }
        }

        Rectangle filterIcon = getFilterIconBounds(node, tree, (TreeItem) event.item);
        if (filterIcon != null) {
            gc.drawImage(DBeaverIcons.getImage(UIIcon.FILTER_SMALL), filterIcon.x, filterIcon.y);
        }
    }

    @Override
    public void performAction(DBNNode node, Tree tree, Event event, boolean defaultAction) {
        if (!defaultAction && isOverFilterIcon(node, tree, event)) {
            TreeNodeFilter.configureFilters(tree.getShell(), node);
        }
    }

    @Nullable
    @Override
    public String getToolTipText(@NotNull DBNNode node, @NotNull Tree tree, @NotNull Event event) {
        if (isOverFilterIcon(node, tree, event)) {
            return UINavigatorMessages.actions_navigator_configure_filters;
        }
        return null;
    }

    @Nullable
    @Override
    public Cursor getCursor(@NotNull DBNNode node, @NotNull Tree tree, @NotNull Event event) {
        if (isOverFilterIcon(node, tree, event)) {
            return tree.getDisplay().getSystemCursor(SWT.CURSOR_HAND);
        }
        return null;
    }

    /**
     * Returns bounds of the filter icon drawn at the right edge of a filtered node,
     * or {@code null} if the node is not filtered or there is no room for the icon after the node text.
     */
    @Nullable
    protected static Rectangle getFilterIconBounds(@NotNull DBNNode node, @NotNull Tree tree, @NotNull TreeItem treeItem) {
        if (!node.isFiltered()) {
            return null;
        }
        Rectangle size = DBeaverIcons.getImage(UIIcon.FILTER_SMALL).getBounds();
        Rectangle item = getItemBounds(getClientArea(tree), treeItem);
        if (item.width < size.width) {
            return null;
        }
        return new Rectangle(
            item.x + item.width - size.width,
            item.y + (item.height - size.height) / 2,
            size.width,
            size.height
        );
    }

    private static boolean isOverFilterIcon(@NotNull DBNNode node, @NotNull Tree tree, @NotNull Event event) {
        TreeItem treeItem = tree.getItem(new Point(event.x, event.y));
        if (treeItem == null) {
            return false;
        }
        Rectangle filterIcon = getFilterIconBounds(node, tree, treeItem);
        return filterIcon != null && event.x >= filterIcon.x && event.x < filterIcon.x + filterIcon.width;
    }

    @NotNull
    protected static Rectangle getClientArea(@NotNull Tree tree) {
        Rectangle client = tree.getClientArea();
        client.x += ELEMENT_MARGIN;
        client.width -= ELEMENT_MARGIN * 2;
        return client;
    }

    @NotNull
    protected static Rectangle getItemBounds(@NotNull Rectangle client, @NotNull TreeItem item) {
        Rectangle bounds = item.getBounds();
        return new Rectangle(
            client.x + bounds.x + bounds.width,
            bounds.y,
            client.width - bounds.x - bounds.width,
            bounds.height
        );
    }
}
