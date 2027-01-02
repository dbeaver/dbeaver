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

import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.viewers.IToolTipProvider;
import org.eclipse.swt.widgets.Shell;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseNode;
import org.jkiss.dbeaver.model.navigator.DBNNode;
import org.jkiss.dbeaver.model.navigator.meta.DBXTreeItem;
import org.jkiss.dbeaver.model.struct.DBSObjectFilter;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.internal.UINavigatorMessages;
import org.jkiss.dbeaver.ui.navigator.UIServiceFilterConfig;
import org.jkiss.dbeaver.ui.navigator.actions.NavigatorHandlerFilterConfig;
import org.jkiss.dbeaver.ui.navigator.database.DatabaseNavigatorTree;

/**
 * Filter settings of a filtered parent node, used by {@link TreeNodeFilterSearch}
 */
public class TreeNodeFilter extends ContextMenuTreeNodeSpecial implements IToolTipProvider {
    
    public TreeNodeFilter(@NotNull DBNNode parent) {
        super(parent);
    }

    @Override
    public String getText(Object element) {
        return getText(false);
    }

    String getText(boolean withSearch) {
        if (DBWorkbench.findService(UIServiceFilterConfig.class) != null && getParent() instanceof DBNDatabaseNode dbNode) {
            DBXTreeItem itemsMeta = dbNode.getItemsMeta();
            DBSObjectFilter filter = itemsMeta == null ? null : dbNode.getNodeFilter(itemsMeta, false);
            if (filter != null) {
                if (filter.isUserFilter()) {
                    return withSearch
                        ? UINavigatorMessages.navigator_nodes_filtered_by_search_and_user_filter_text
                        : UINavigatorMessages.navigator_nodes_filtered_by_user_filter_text;
                }
                return withSearch
                    ? UINavigatorMessages.navigator_nodes_filtered_by_search_and_all_users_filter_text
                    : UINavigatorMessages.navigator_nodes_filtered_by_all_users_filter_text;
            }
        }
        return withSearch
            ? UINavigatorMessages.navigator_nodes_filtered_by_search_and_filter_text
            : UINavigatorMessages.navigator_nodes_filtered_by_settings_text;
    }

    @Override
    public String getToolTipText(Object element) {
        return UINavigatorMessages.navigator_nodes_filtered_by_settings_tip;
    }

    @Override
    public boolean handleDefaultAction(@NotNull DatabaseNavigatorTree navigatorTree) {
        configureFilters(navigatorTree);
        return true;
    }

    @Override
    public void fillContextMenu(@NotNull MenuManager menu, @NotNull DatabaseNavigatorTree navigatorTree) {
        menu.add(new Action(UINavigatorMessages.actions_navigator_configure_filters) {
            @Override
            public void run() {
                configureFilters(navigatorTree);
            }
        });
    }

    public void configureFilters(@NotNull DatabaseNavigatorTree navigatorTree) {
        configureFilters(navigatorTree.getShell(), getParent());
    }

    public static void configureFilters(@NotNull Shell shell, @NotNull DBNNode node) {
        // Managers cannot filter some nodes (databases specifically)
        if (node instanceof DBNDatabaseNode dbNode && canNodeBeFilteredByUser(dbNode)) {
            NavigatorHandlerFilterConfig.configureFilters(shell, dbNode);
        }
    }

    private static boolean canNodeBeFilteredByUser(@NotNull DBNDatabaseNode dbNode) {
        UIServiceFilterConfig serviceFilterConfig = DBWorkbench.findService(UIServiceFilterConfig.class);
        return serviceFilterConfig == null || serviceFilterConfig.canBeFilteredByUser(dbNode);
    }
}
