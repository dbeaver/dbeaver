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

import org.eclipse.jface.layout.RowLayoutFactory;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Link;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;
import org.eclipse.swt.widgets.Text;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.UIIcon;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.TitledComposite;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;
import org.jkiss.dbeaver.ui.internal.UIMessages;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

final class DDMcpAppLinks {
    private static final String CHATGPT_PLUGIN_URL =
        "https://chatgpt.com/plugins/plugin_asdk_app_6b2253d25c388191b889401e3fc5c39c?search=datadam";
    private static final String CLAUDE_CONNECTOR_URL = "https://claude.ai/directory/datadam";
    // Only the shared public endpoint belongs in links sent to external apps.
    private static final String MCP_SERVER_URL = "https://mcp.datadam.com/mcp";
    private static final String GEMINI_INSTALL_URL = "https://gemini.google.com/customize/connectors?mcp_url="
        + encodeParameter(MCP_SERVER_URL);
    private static final String GEMINI_SETUP_GUIDE = "https://support.google.com/gemini/answer/17209137?hl=en";
    private static final String MCP_CONFIG = "{\"url\":\"" + MCP_SERVER_URL + "\"}";
    // Cursor and LM Studio accept the same Base64-encoded JSON configuration.
    private static final String INSTALL_PARAMS = "?name=DataDam&config="
        + encodeParameter(Base64.getEncoder().encodeToString(MCP_CONFIG.getBytes(StandardCharsets.UTF_8)));
    private static final String CURSOR_INSTALL_URL = "https://cursor.com/en/install-mcp" + INSTALL_PARAMS;
    private static final String LM_STUDIO_INSTALL_URL = "https://lmstudio.ai/install-mcp" + INSTALL_PARAMS;
    private static final String LM_STUDIO_GUIDE = "https://lmstudio.ai/docs/app/mcp";
    private static final String VS_CODE_CONFIG = "{\"type\":\"http\",\"url\":\"" + MCP_SERVER_URL + "\"}";
    private static final String VS_CODE_INSTALL_URL = "https://insiders.vscode.dev/redirect/mcp/install?name=DataDam&config="
        + encodeParameter(VS_CODE_CONFIG);
    private static final String SETUP_GUIDE = DDUIUtils.getDocumentationUrl("Connect-AI-Apps/#");
    private static final String OTHER_APPS_GUIDE = SETUP_GUIDE + "connect-an-ai-app-by-url";
    private static final String CLIENT_GUIDE = "https://github.com/dbeaver/datadam-mcp/blob/devel/docs/clients.md#";
    private static final int COLUMN_SPACING = 18;
    private static final int LINK_SPACING = 8;
    private static final int COPY_FEEDBACK_MS = 2000;

    private DDMcpAppLinks() {
    }

    @NotNull
    private static String encodeParameter(@NotNull String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    @NotNull
    static Composite create(@NotNull Composite parent) {
        TitledComposite section = new TitledComposite(parent, SWT.NONE, 0);
        section.setText(DDTrackingUIMessages.mcp_apps_title);
        final Menu guides = createGuidesMenu(section);
        Composite links = UIUtils.createComposite(section, 2);
        section.setClient(links);
        GridLayout layout = (GridLayout) links.getLayout();
        layout.marginTop = 5;
        layout.horizontalSpacing = COLUMN_SPACING;
        layout.verticalSpacing = LINK_SPACING;

        createGroup(links, guides, DDTrackingUIMessages.mcp_apps_chats,
            new App(DDTrackingUIMessages.mcp_apps_chatgpt, CHATGPT_PLUGIN_URL, SETUP_GUIDE + "connect-chatgpt"),
            new App(DDTrackingUIMessages.mcp_apps_claude, CLAUDE_CONNECTOR_URL, SETUP_GUIDE + "connect-claude"),
            new App(DDTrackingUIMessages.mcp_apps_gemini, GEMINI_INSTALL_URL, GEMINI_SETUP_GUIDE),
            new App(DDTrackingUIMessages.mcp_apps_lm_studio, LM_STUDIO_INSTALL_URL, LM_STUDIO_GUIDE));
        createGroup(links, guides, DDTrackingUIMessages.mcp_apps_editors,
            new App(DDTrackingUIMessages.mcp_apps_cursor, CURSOR_INSTALL_URL, CLIENT_GUIDE + "cursor"),
            new App(DDTrackingUIMessages.mcp_apps_vs_code, VS_CODE_INSTALL_URL, CLIENT_GUIDE + "vs-code"));
        new MenuItem(guides, SWT.SEPARATOR);
        addGuide(guides, DDTrackingUIMessages.mcp_apps_other, OTHER_APPS_GUIDE);
        createServerUrl(links);

        // Stack the labels above their controls before the longest row starts wrapping.
        int fullWidth = links.computeSize(SWT.DEFAULT, SWT.DEFAULT).x;
        links.addListener(SWT.Resize, event -> {
            int columns = links.getClientArea().width < fullWidth ? 1 : 2;
            if (layout.numColumns != columns) {
                layout.numColumns = columns;
                links.requestLayout();
            }
        });
        return section;
    }

    @NotNull
    private static Menu createGuidesMenu(@NotNull TitledComposite section) {
        Link link = new Link(section, SWT.NONE);
        link.setText("<a>" + DDTrackingUIMessages.mcp_apps_guides + " ▾</a>");
        section.setHeaderControl(link);
        Menu menu = new Menu(link);
        link.setMenu(menu);
        link.addSelectionListener(SelectionListener.widgetSelectedAdapter(event -> {
            menu.setLocation(link.toDisplay(0, link.getSize().y));
            menu.setVisible(true);
        }));
        return menu;
    }

    private static void createGroup(
        @NotNull Composite parent,
        @NotNull Menu guides,
        @NotNull String group,
        @NotNull App... apps
    ) {
        UIUtils.createLabel(parent, group).setLayoutData(new GridData(SWT.BEGINNING, SWT.TOP, false, false));
        Composite row = new Composite(parent, SWT.NONE);
        row.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        row.setLayout(RowLayoutFactory.fillDefaults().wrap(true).spacing(LINK_SPACING).create());
        for (App app : apps) {
            Link link = UIUtils.createLink(row, "<a>" + NLS.bind(UIMessages.link_external_label, app.name) + "</a>",
                SelectionListener.widgetSelectedAdapter(event -> UIUtils.openWebBrowser(app.url)));
            link.setToolTipText(app.url);
            addGuide(guides, app.name, app.guide);
        }
    }

    private static void addGuide(@NotNull Menu menu, @NotNull String app, @NotNull String url) {
        MenuItem item = new MenuItem(menu, SWT.PUSH);
        item.setText(NLS.bind(UIMessages.link_external_label, app));
        item.addSelectionListener(SelectionListener.widgetSelectedAdapter(event -> UIUtils.openWebBrowser(url)));
    }

    private static void createServerUrl(@NotNull Composite parent) {
        UIUtils.createLabel(parent, DDTrackingUIMessages.mcp_apps_url);
        Composite row = UIUtils.createComposite(parent, 2);
        row.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        Text url = new Text(row, SWT.READ_ONLY | SWT.BORDER | SWT.LEFT_TO_RIGHT);
        url.setText(MCP_SERVER_URL);
        url.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        ToolBar actions = new ToolBar(row, SWT.FLAT);
        ToolItem copy = UIUtils.createToolItem(actions, DDTrackingUIMessages.mcp_apps_copy_url, UIIcon.COPY, null);
        Runnable restoreIcon = () -> {
            if (!copy.isDisposed()) {
                copy.setImage(DBeaverIcons.getImage(UIIcon.COPY));
                copy.setToolTipText(DDTrackingUIMessages.mcp_apps_copy_url);
            }
        };
        copy.addSelectionListener(SelectionListener.widgetSelectedAdapter(event -> {
            UIUtils.setClipboardContents(copy.getDisplay(), TextTransfer.getInstance(), MCP_SERVER_URL);
            copy.setImage(DBeaverIcons.getImage(UIIcon.ACCEPT));
            copy.setToolTipText(DDTrackingUIMessages.mcp_apps_copied);
            copy.getDisplay().timerExec(COPY_FEEDBACK_MS, restoreIcon);
        }));
        UIUtils.createToolItem(actions, DDTrackingUIMessages.mcp_apps_other_guide, DBIcon.SMALL_QUESTION,
            SelectionListener.widgetSelectedAdapter(event -> UIUtils.openWebBrowser(OTHER_APPS_GUIDE)));
    }

    private record App(@NotNull String name, @NotNull String url, @NotNull String guide) {
    }
}
