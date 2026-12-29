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

import org.eclipse.e4.ui.model.application.ui.SideValue;
import org.eclipse.e4.ui.model.application.ui.basic.MTrimmedWindow;
import org.eclipse.e4.ui.model.application.ui.basic.MWindow;
import org.eclipse.e4.ui.model.application.ui.menu.MToolControl;
import org.eclipse.e4.ui.workbench.IWorkbench;
import org.eclipse.e4.ui.workbench.modeling.EModelService;
import org.eclipse.ui.IPerspectiveDescriptor;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.PerspectiveAdapter;
import org.eclipse.ui.application.IWorkbenchWindowConfigurer;
import org.eclipse.ui.contexts.IContextActivation;
import org.eclipse.ui.contexts.IContextService;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.core.WorkbenchContextListener;
import org.jkiss.dbeaver.model.ai.registry.AISettingsEventListener;
import org.jkiss.dbeaver.model.ai.registry.AISettingsManager;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceListener;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.IActionConstants;
import org.jkiss.dbeaver.ui.IWorkbenchWindowInitializer;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.perspective.DBeaverPerspective;
import org.jkiss.dbeaver.utils.PrefUtils;

public final class WorkModeInitializer extends PerspectiveAdapter implements IWorkbenchWindowInitializer {
    private static final Log log = Log.getLog(WorkModeInitializer.class);
    // Keep the tag stored in workbench layouts by earlier Experimental builds.
    private static final String HIDDEN_BY_AI = "com.dbeaver.ui.ai.experimental.hidden";
    private static final String[] SQL_TOOLBAR_ELEMENTS = {
        "org.jkiss.dbeaver.menu.sql.open",
        "dbeaver-transactions",
        "dbeaver-transaction-monitor",
        "dbeaver-connection-selector"
    };

    private IWorkbenchWindow window;
    private MToolControl switcher;
    @Nullable
    private IContextActivation context;

    @Override
    public void initializeWorkbenchWindow(@NotNull IWorkbenchWindowConfigurer configurer) {
        window = configurer.getWindow();
        var store = DBWorkbench.getPlatform().getPreferenceStore();
        store.setDefault(WorkModePreferences.AI_FIRST, false);
        store.setDefault(WorkModePreferences.SHOW_SWITCHER, true);

        // Keep the switcher at the end of the bottom trim, outside the editor's status line.
        var modelService = window.getService(EModelService.class);
        var bottomTrim = modelService.getTrim(window.getService(MTrimmedWindow.class), SideValue.BOTTOM);
        switcher = modelService.createModelElement(MToolControl.class);
        switcher.setElementId("org.jkiss.dbeaver.workMode");
        switcher.setContributionURI("bundleclass://org.jkiss.dbeaver.ui.workmode/" + WorkModeSwitcher.class.getName());
        switcher.getPersistedState().put(IWorkbench.PERSIST_STATE, Boolean.FALSE.toString());
        switcher.setToBeRendered(false);
        bottomTrim.getChildren().add(switcher);
        window.addPerspectiveListener(this);

        DBPPreferenceListener preferences = event -> {
            if (WorkModePreferences.AI_FIRST.equals(event.getProperty())
                || WorkModePreferences.SHOW_SWITCHER.equals(event.getProperty())) {
                UIUtils.asyncExec(this::applySettings);
            }
        };
        store.addPropertyChangeListener(preferences);
        var manager = AISettingsManager.getInstance();
        AISettingsEventListener availability = settings -> UIUtils.asyncExec(this::applySettings);
        manager.addChangedListener(availability);
        window.getShell().addDisposeListener(event -> {
            store.removePropertyChangeListener(preferences);
            manager.removeChangedListener(availability);
            window.removePerspectiveListener(this);
        });
        applySettings();
    }

    private void applySettings() {
        if (window.getShell() == null || window.getShell().isDisposed()) {
            return;
        }
        var availability = AISettingsManager.getInstance().getAvailability();
        var page = window.getActivePage();
        if (availability == null || page == null || page.getPerspective() == null) {
            return;
        }
        var store = DBWorkbench.getPlatform().getPreferenceStore();
        boolean visible = availability.aiEnabled() && store.getBoolean(WorkModePreferences.SHOW_SWITCHER);
        switcher.setToBeRendered(visible);
        String current = page.getPerspective().getId();
        if (!DBeaverPerspective.PERSPECTIVE_ID.equals(current) && !AIFirstPerspective.ID.equals(current)) {
            return;
        }
        boolean aiFirst = availability.aiEnabled() && store.getBoolean(WorkModePreferences.AI_FIRST);
        if (aiFirst != AIFirstPerspective.ID.equals(current)) {
            var registry = window.getWorkbench().getPerspectiveRegistry();
            String target = aiFirst ? AIFirstPerspective.ID : DBeaverPerspective.PERSPECTIVE_ID;
            var perspective = registry.findPerspectiveWithId(target);
            if (perspective != null) {
                page.setPerspective(perspective);
            }
        } else {
            updateWindow(aiFirst);
            if (aiFirst && page.findView(IActionConstants.CHAT_VIEW_ID) == null) {
                showChat(page);
            }
        }
    }

    @Override
    public void perspectiveActivated(@NotNull IWorkbenchPage page, @NotNull IPerspectiveDescriptor perspective) {
        boolean aiFirst = AIFirstPerspective.ID.equals(perspective.getId());
        if (aiFirst) {
            var availability = AISettingsManager.getInstance().getAvailability();
            if (availability == null || !availability.aiEnabled()) {
                UIUtils.asyncExec(this::applySettings);
                return;
            }
        }
        updateWindow(aiFirst);
        if (aiFirst || DBeaverPerspective.PERSPECTIVE_ID.equals(perspective.getId())) {
            var store = DBWorkbench.getPlatform().getPreferenceStore();
            if (store.getBoolean(WorkModePreferences.AI_FIRST) != aiFirst) {
                store.setValue(WorkModePreferences.AI_FIRST, aiFirst);
                PrefUtils.savePreferenceStore(store);
            }
        }
        if (aiFirst) {
            showChat(page);
        }
    }

    private void showChat(@NotNull IWorkbenchPage page) {
        try {
            page.showView(IActionConstants.CHAT_VIEW_ID, null, IWorkbenchPage.VIEW_VISIBLE);
        } catch (PartInitException e) {
            log.error("Cannot show AI Chat", e);
        }
    }

    private void updateWindow(boolean aiFirst) {
        var service = window.getService(IContextService.class);
        if (aiFirst && context == null) {
            context = service.activateContext(WorkbenchContextListener.PERSPECTIVE_CONTEXT_ID);
        } else if (!aiFirst && context != null) {
            service.deactivateContext(context);
            context = null;
        }

        // Eclipse persists toolbar state across restarts. Only restore items hidden by this perspective.
        var model = window.getService(MWindow.class);
        var modelService = window.getService(EModelService.class);
        for (String id : SQL_TOOLBAR_ELEMENTS) {
            var element = modelService.find(id, model);
            if (element == null) {
                continue;
            }
            if (aiFirst && element.isToBeRendered()) {
                element.getTags().add(HIDDEN_BY_AI);
                element.setToBeRendered(false);
            } else if (!aiFirst && element.getTags().remove(HIDDEN_BY_AI)) {
                element.setToBeRendered(true);
            }
        }
    }
}
