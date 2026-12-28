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
package org.jkiss.dbeaver.ui.datadam;

import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.accessibility.AccessibleAdapter;
import org.eclipse.swt.accessibility.AccessibleEvent;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Link;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.datadam.DDEndpoints;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.TitledComposite;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;
import org.jkiss.dbeaver.ui.internal.UIMessages;

import java.net.URI;

final class DDMcpAppLinks {
    private static final String CHATGPT_PLUGIN_URL =
        "https://chatgpt.com/plugins/plugin_asdk_app_6b2253d25c388191b889401e3fc5c39c?search=datadam";
    private static final String CLAUDE_CONNECTORS_URL = "https://claude.ai/customize/connectors";
    private static final String SETUP_GUIDE = "Connect-AI-Apps/#";
    private static final int COLUMN_SPACING = 18;

    private DDMcpAppLinks() {
    }

    @NotNull
    static Composite create(@NotNull Composite parent) {
        TitledComposite section = new TitledComposite(parent, SWT.NONE, 0);
        section.setText(DDTrackingUIMessages.mcp_apps_title);
        Composite links = UIUtils.createComposite(section, 3);
        section.setClient(links);
        GridLayout layout = (GridLayout) links.getLayout();
        layout.horizontalSpacing = COLUMN_SPACING;
        AppRow[] rows = {
            createRow(links, DDTrackingUIMessages.mcp_apps_chatgpt, DDTrackingUIMessages.mcp_apps_open_plugin,
                CHATGPT_PLUGIN_URL, "connect-chatgpt"),
            createRow(links, DDTrackingUIMessages.mcp_apps_claude, DDTrackingUIMessages.mcp_apps_open_connectors,
                CLAUDE_CONNECTORS_URL, "connect-claude"),
            createRow(links, DDTrackingUIMessages.mcp_apps_other, DDTrackingUIMessages.mcp_apps_get_url,
                URI.create(DDEndpoints.getAccountBaseUrl()).resolve("/mcp").toString(), "connect-an-ai-app-by-url")
        };

        // Move each app name above its links when the translated columns no longer fit.
        int fullWidth = links.computeSize(SWT.DEFAULT, SWT.DEFAULT).x;
        links.addListener(SWT.Resize, event -> {
            int columns = links.getClientArea().width < fullWidth ? 2 : 3;
            if (layout.numColumns != columns) {
                layout.numColumns = columns;
                layout.horizontalSpacing = columns == 2 ? 8 : COLUMN_SPACING;
                for (AppRow row : rows) {
                    row.name.horizontalSpan = columns == 2 ? 2 : 1;
                    row.action.grabExcessHorizontalSpace = columns == 2;
                }
                links.requestLayout();
            }
        });
        return section;
    }

    @NotNull
    private static AppRow createRow(
        @NotNull Composite parent,
        @NotNull String app,
        @NotNull String action,
        @NotNull String url,
        @NotNull String guideAnchor
    ) {
        GridData nameData = new GridData();
        GridData actionData = new GridData();
        UIUtils.createLabel(parent, app).setLayoutData(nameData);
        createLink(parent, app, action, url).setLayoutData(actionData);
        createLink(parent, app, DDTrackingUIMessages.mcp_apps_setup_guide, DDUIUtils.getDocumentationUrl(SETUP_GUIDE + guideAnchor));
        return new AppRow(nameData, actionData);
    }

    @NotNull
    private static Link createLink(@NotNull Composite parent, @NotNull String app, @NotNull String text, @NotNull String url) {
        Link link = UIUtils.createLink(parent, "<a>" + NLS.bind(UIMessages.link_external_label, text) + "</a>",
            SelectionListener.widgetSelectedAdapter(event -> UIUtils.openWebBrowser(url)));
        link.setToolTipText(url);
        link.getAccessible().addAccessibleListener(new AccessibleAdapter() {
            @Override
            public void getName(@NotNull AccessibleEvent event) {
                event.result = app + " – " + text;
            }
        });
        return link;
    }

    private record AppRow(@NotNull GridData name, @NotNull GridData action) {
    }
}
