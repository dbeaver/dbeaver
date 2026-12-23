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
package org.jkiss.dbeaver.ui.app.standalone.update;

import org.eclipse.e4.core.services.events.IEventBroker;
import org.eclipse.e4.ui.model.application.ui.menu.MHandledMenuItem;
import org.eclipse.e4.ui.workbench.UIEvents;
import org.eclipse.e4.ui.workbench.modeling.EModelService;
import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.commands.ICommandImageService;
import org.eclipse.ui.internal.Workbench;
import org.eclipse.ui.internal.commands.CommandImageManager;
import org.eclipse.ui.internal.commands.CommandImageService;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.UIIcon;

final class SoftwareMenuPatcher {
    private static boolean installed;

    private SoftwareMenuPatcher() {
    }

    static void patchSoftwareMenuIcons(@NotNull IWorkbenchWindow window) {
        if (window.getService(ICommandImageService.class) instanceof CommandImageService images) {
            bindImage(images, CheckForUpdateAction.P2_UPDATE_COMMAND, UIIcon.SOFTWARE_UPDATE);
            bindImage(images, CheckForUpdateAction.P2_INSTALL_COMMAND, UIIcon.SOFTWARE_INSTALL);
        }
        if (installed || !(window.getWorkbench() instanceof Workbench workbench)) {
            return;
        }
        installed = true;
        EModelService modelService = workbench.getService(EModelService.class);
        if (modelService != null) {
            for (MHandledMenuItem item : modelService.findElements(workbench.getApplication(), null, MHandledMenuItem.class)) {
                patchSoftwareMenuIcon(item);
            }
        }
        IEventBroker broker = workbench.getService(IEventBroker.class);
        if (broker != null) {
            // P2 can recreate menu items after startup or replace their icon URIs.
            broker.subscribe(UIEvents.UIElement.TOPIC_WIDGET, event -> {
                if (event.getProperty(UIEvents.EventTags.NEW_VALUE) != null
                    && event.getProperty(UIEvents.EventTags.ELEMENT) instanceof MHandledMenuItem item) {
                    patchSoftwareMenuIcon(item);
                }
            });
            broker.subscribe(UIEvents.UILabel.TOPIC_ICONURI, event -> {
                if (event.getProperty(UIEvents.EventTags.ELEMENT) instanceof MHandledMenuItem item) {
                    patchSoftwareMenuIcon(item);
                }
            });
        }
    }

    private static void bindImage(@NotNull CommandImageService images, @NotNull String commandId, @NotNull DBIcon icon) {
        ImageDescriptor descriptor = DBeaverIcons.getImageDescriptor(icon);
        images.bind(commandId, CommandImageManager.TYPE_DEFAULT, null, descriptor);
        images.bind(commandId, CommandImageManager.TYPE_HOVER, null, descriptor);
        images.bind(commandId, CommandImageManager.TYPE_DISABLED, null, (ImageDescriptor) null);
    }

    private static void patchSoftwareMenuIcon(@NotNull MHandledMenuItem item) {
        String commandId = item.getCommand() == null ? item.getElementId() : item.getCommand().getElementId();
        String iconURI = null;
        if (CheckForUpdateAction.P2_UPDATE_COMMAND.equals(commandId)) {
            iconURI = UIIcon.SOFTWARE_UPDATE.getLocation();
        } else if (CheckForUpdateAction.P2_INSTALL_COMMAND.equals(commandId)) {
            iconURI = UIIcon.SOFTWARE_INSTALL.getLocation();
        }
        if (iconURI != null && !iconURI.equals(item.getIconURI())) {
            item.setIconURI(iconURI);
        }
    }
}
