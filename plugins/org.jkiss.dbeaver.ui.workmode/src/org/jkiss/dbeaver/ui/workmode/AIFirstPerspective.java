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
package org.jkiss.dbeaver.ui.workmode;

import org.eclipse.ui.IPageLayout;
import org.eclipse.ui.IPerspectiveFactory;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ui.IActionConstants;
import org.jkiss.dbeaver.ui.navigator.database.DatabaseNavigatorView;
import org.jkiss.dbeaver.ui.navigator.project.ProjectExplorerView;
import org.jkiss.dbeaver.ui.navigator.project.ProjectNavigatorView;
import org.jkiss.dbeaver.ui.perspective.DBeaverPerspective;
import org.jkiss.dbeaver.ui.views.process.ShellProcessView;
import org.jkiss.dbeaver.ui.views.qm.QueryManagerView;

public final class AIFirstPerspective implements IPerspectiveFactory {
    static final String ID = "org.jkiss.dbeaver.core.perspective.ai";

    @Override
    public void createInitialLayout(@NotNull IPageLayout layout) {
        String editorArea = layout.getEditorArea();
        var navigation = layout.createFolder(DBeaverPerspective.FOLDER_NAVIGATION, IPageLayout.LEFT, 0.18f, editorArea);
        navigation.addView(DatabaseNavigatorView.VIEW_ID);
        navigation.addView(ProjectNavigatorView.VIEW_ID);
        layout.addView(ProjectExplorerView.VIEW_ID, IPageLayout.BOTTOM, 0.6f, DBeaverPerspective.FOLDER_NAVIGATION);

        var chat = layout.createFolder(DBeaverPerspective.FOLDER_RIGHT, IPageLayout.RIGHT, 0.55f, editorArea);
        chat.addView(IActionConstants.CHAT_VIEW_ID);
        chat.addPlaceholder(IPageLayout.ID_OUTLINE);
        chat.addPlaceholder(IPageLayout.ID_PROP_SHEET);
        chat.addPlaceholder(IActionConstants.HELP_VIEW_ID);

        var bottom = layout.createPlaceholderFolder(DBeaverPerspective.FOLDER_BOTTOM_RIGHT, IPageLayout.BOTTOM, 0.7f, editorArea);
        bottom.addPlaceholder(IActionConstants.LOG_VIEW_ID);
        bottom.addPlaceholder(QueryManagerView.VIEW_ID);
        bottom.addPlaceholder(ShellProcessView.VIEW_ID);
        bottom.addPlaceholder(IPageLayout.ID_PROGRESS_VIEW);
    }
}
