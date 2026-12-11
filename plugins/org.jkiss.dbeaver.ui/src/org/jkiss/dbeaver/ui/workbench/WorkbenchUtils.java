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
package org.jkiss.dbeaver.ui.workbench;

import org.eclipse.core.runtime.IAdaptable;
import org.eclipse.e4.ui.model.application.ui.basic.MPart;
import org.eclipse.e4.ui.model.application.ui.basic.MTrimElement;
import org.eclipse.jface.preference.IPreferenceNode;
import org.eclipse.jface.preference.IPreferencePage;
import org.eclipse.jface.preference.PreferenceManager;
import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.widgets.Control;
import org.eclipse.ui.IWorkbenchPartSite;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.internal.PartSite;
import org.eclipse.ui.internal.WorkbenchWindow;
import org.eclipse.ui.internal.dialogs.PropertyPageContributorManager;
import org.eclipse.ui.internal.dialogs.RegistryPageContributor;
import org.eclipse.ui.internal.dialogs.WorkbenchPreferenceNode;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBIconComposite;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.utils.ResourceUtils;

import java.io.IOException;
import java.net.URL;
import java.util.*;

public class WorkbenchUtils {
    private static final Log log = Log.getLog(WorkbenchUtils.class);
    private static final String PERSPECTIVE_SPACER_ID = "PerspectiveSpacer";

    public static void positionNotificationToolbar(@NotNull IWorkbenchWindow window, @NotNull String toolbarId) {
        if (!(window instanceof WorkbenchWindow workbenchWindow)) {
            return;
        }
        var topTrim = workbenchWindow.getTopTrim();
        if (topTrim.getChildren().stream().noneMatch(element -> PERSPECTIVE_SPACER_ID.equals(element.getElementId()))) {
            return;
        }
        // TrimBarLayout uses SWT child order; moving only the model does not fix first-launch positioning.
        for (MTrimElement element : topTrim.getChildren()) {
            if (toolbarId.equals(element.getElementId()) && element.getWidget() instanceof Control control) {
                control.moveBelow(null);
                control.getParent().layout(true, true);
            }
        }
    }

    @Nullable
    public static String getEditorIconLocation(@NotNull IWorkbenchPartSite site) {
        // Nested editor sites share the outer part; their icons must not replace its title icon.
        if (site instanceof PartSite partSite) {
            String location = partSite.getModel().getIconURI();
            if (DBeaverIcons.isImageAvailable(location)) {
                return location;
            }
        }
        return null;
    }

    public static void persistEditorIcon(@Nullable IWorkbenchPartSite site, @NotNull ImageDescriptor descriptor) {
        if (site instanceof PartSite partSite && descriptor instanceof IAdaptable adaptable) {
            URL url = adaptable.getAdapter(URL.class);
            if (url == null && adaptable.getAdapter(DBPImage.class) instanceof DBIconComposite composite) {
                // Persist the base icon, not transient connection-state overlays, without changing the live title image.
                DBPImage base = composite.getMain();
                while (base instanceof DBIconComposite nested) {
                    base = nested.getMain();
                }
                if (DBeaverIcons.getImageDescriptor(base) instanceof IAdaptable baseDescriptor) {
                    url = baseDescriptor.getAdapter(URL.class);
                }
            }
            if (url != null) {
                try {
                    url = ResourceUtils.resolveBundleURL(url);
                } catch (IOException e) {
                    log.debug("Error resolving editor icon location", e);
                    return;
                }
                // Eclipse persists iconURI, but its dynamic title-image override is transient.
                MPart part = partSite.getModel();
                String location = url.toExternalForm();
                // CompatibilityEditor resets iconURI to the editor-type icon after createPartControl().
                UIUtils.asyncExec(() -> {
                    if (part.getContext() != null && !location.equals(part.getIconURI())) {
                        part.setIconURI(location);
                    }
                });
            }
        }
    }

    public static boolean isPreferencePageExists(@NotNull String pageId) {
        return PlatformUI.getWorkbench().getPreferenceManager().find(pageId) != null;
    }

    public static void removePreferencePages(@NotNull String ... pageIds) {
        // Remove unneeded pref pages and override font preferences page
        PreferenceManager pm = PlatformUI.getWorkbench().getPreferenceManager();

        for (String epp : pageIds) {
            pm.remove(epp);
        }
    }

    public static void removePropertyPages(@NotNull String ... pageIds) {
        PropertyPageContributorManager manager = PropertyPageContributorManager.getManager();
        List<RegistryPageContributor> applicableContributors = new LinkedList<>((Collection<RegistryPageContributor>) manager.getContributors().stream().findFirst().get());
        for (RegistryPageContributor applicableContributor : applicableContributors) {
            Optional<String> first = Arrays.stream(pageIds).filter(it -> it.equals(applicableContributor.getPageId())).findFirst();
            if  (first.isPresent()) {
                manager.unregisterContributor(applicableContributor, Object.class.getName());
            }
        }
    }

    public static void movePreferencePages(
        @NotNull String[] pageIds,
        @NotNull String toPage
    ) {
        PreferenceManager pm = PlatformUI.getWorkbench().getPreferenceManager();

        for (String pageId : pageIds)  {
            IPreferenceNode uiPage = pm.remove(pageId);
            if (uiPage != null) {
                pm.addTo(toPage, uiPage);
            }
        }
    }

    public static void movePreferencePage(
        @NotNull String pageId,
        @NotNull String toPage,
        @NotNull String label
    ) {
        PreferenceManager preferenceManager = PlatformUI.getWorkbench().getPreferenceManager();
        IPreferenceNode node = preferenceManager.remove(pageId);
        if (node instanceof WorkbenchPreferenceNode workbenchNode) {
            RenamedPreferenceNode renamedNode = new RenamedPreferenceNode(workbenchNode, label);
            preferenceManager.addTo(toPage, renamedNode);
            for (IPreferenceNode child : workbenchNode.getSubNodes()) {
                workbenchNode.remove(child);
                preferenceManager.addTo(toPage, child);
            }
        } else if (node != null) {
            preferenceManager.addTo(toPage, node);
        }
    }

    private static class RenamedPreferenceNode extends WorkbenchPreferenceNode {
        private final WorkbenchPreferenceNode originalNode;
        private final String label;

        private RenamedPreferenceNode(@NotNull WorkbenchPreferenceNode originalNode, @NotNull String label) {
            super(originalNode.getId(), originalNode.getConfigurationElement());
            this.originalNode = originalNode;
            this.label = label;
        }

        @Override
        public String getLabelText() {
            return label;
        }

        @Override
        public Image getLabelImage() {
            return originalNode.getLabelImage();
        }

        @Override
        public void createPage() {
            originalNode.createPage();
            setPage(originalNode.getPage());
            if (getPage() != null) {
                getPage().setTitle(label);
            }
        }

        @Override
        public IPreferencePage getPage() {
            return originalNode.getPage();
        }

        @Override
        public void setPage(IPreferencePage page) {
            originalNode.setPage(page);
        }

        @Override
        public void disposeResources() {
            originalNode.disposeResources();
        }

        @Override
        public int getPriority() {
            return originalNode.getPriority();
        }

        @Override
        public void setPriority(int priority) {
            originalNode.setPriority(priority);
        }

        @Override
        public <T> T getAdapter(Class<T> adapter) {
            return originalNode.getAdapter(adapter);
        }
    }
}
