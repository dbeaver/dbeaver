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
package org.jkiss.dbeaver.ui.app.standalone.internal;

import org.eclipse.core.runtime.*;
import org.eclipse.e4.core.services.events.IEventBroker;
import org.eclipse.e4.ui.model.application.MApplicationElement;
import org.eclipse.e4.ui.model.application.descriptor.basic.MPartDescriptor;
import org.eclipse.e4.ui.model.application.ui.advanced.MPlaceholder;
import org.eclipse.e4.ui.model.application.ui.basic.MPart;
import org.eclipse.e4.ui.model.application.ui.menu.MHandledMenuItem;
import org.eclipse.e4.ui.workbench.UIEvents;
import org.eclipse.e4.ui.workbench.modeling.EModelService;
import org.eclipse.osgi.service.datalocation.Location;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.internal.Workbench;
import org.eclipse.ui.internal.e4.compatibility.CompatibilityEditor;
import org.eclipse.ui.internal.e4.compatibility.CompatibilityPart;
import org.eclipse.ui.internal.menus.MenuHelper;
import org.eclipse.ui.internal.registry.IWorkbenchRegistryConstants;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.IActionConstants;
import org.jkiss.dbeaver.ui.UIIcon;
import org.jkiss.dbeaver.ui.app.standalone.update.CheckForUpdateAction;
import org.jkiss.dbeaver.ui.editors.DatabaseEditorInputFactory;
import org.jkiss.dbeaver.ui.navigator.database.DatabaseBrowserView;
import org.jkiss.dbeaver.utils.RuntimeUtils;
import org.jkiss.utils.xml.XMLException;
import org.jkiss.utils.xml.XMLUtils;
import org.w3c.dom.Attr;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import java.io.IOException;
import java.io.OutputStream;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

public final class WorkbenchPatcher {
    private static final Log log = Log.getLog(WorkbenchPatcher.class);
    private static final String NL_STATE_FILENAME = "last_nl.properties";
    private static final String NL_STATE_KEY = "eclipse.last.nl";
    private static final String DASHBOARD_VIEW_ID = "org.jkiss.dbeaver.ui.dashboardView";
    private static final String ERROR_LOG_ICON_URI = DBIcon.SMALL_ERROR.getLocation();
    private static final String DEBUG_VIEW_ICON_URI = RuntimeUtils.makePlatformResourceUrl(
        IActionConstants.DEBUG_UI_PLUGIN_ID, "icons/debug_config.svg");
    private static final String SOFTWARE_UPDATE_ICON_URI = UIIcon.SOFTWARE_UPDATE.getLocation();
    private static final String SOFTWARE_INSTALL_ICON_URI = UIIcon.SOFTWARE_INSTALL.getLocation();

    private WorkbenchPatcher() {
    }

    public static void patchViewIcons(@NotNull Workbench workbench) {
        // Eclipse and DBeaver both contribute Error Log; the descriptor may keep Eclipse's icon.
        patchViewIcon(workbench, IActionConstants.LOG_VIEW_ID, ERROR_LOG_ICON_URI);
        if (Platform.getBundle(IActionConstants.DEBUG_UI_PLUGIN_ID) != null) {
            patchViewIcon(workbench, IActionConstants.DEBUG_VIEW_ID, DEBUG_VIEW_ICON_URI);
        }
    }

    private static void patchViewIcon(
        @NotNull Workbench workbench,
        @NotNull String viewId,
        @NotNull String iconURI
    ) {
        for (MPartDescriptor descriptor : workbench.getApplication().getDescriptors()) {
            if (viewId.equals(descriptor.getElementId())) {
                descriptor.setIconURI(iconURI);
            }
        }
        EModelService modelService = workbench.getService(EModelService.class);
        if (modelService != null) {
            for (MPart part : modelService.findElements(workbench.getApplication(), viewId, MPart.class)) {
                part.setIconURI(iconURI);
            }
        }
    }

    public static void patchSoftwareMenuIcons(@NotNull Workbench workbench) {
        EModelService modelService = workbench.getService(EModelService.class);
        if (modelService != null) {
            for (MHandledMenuItem item : modelService.findElements(workbench.getApplication(), null, MHandledMenuItem.class)) {
                patchSoftwareMenuIcon(item);
            }
        }

        IEventBroker broker = workbench.getService(IEventBroker.class);
        if (broker != null) {
            // p2 can recreate its menu items after startup; update each new widget and any later icon changes.
            broker.subscribe(UIEvents.UIElement.TOPIC_WIDGET, event -> {
                if (event.getProperty(UIEvents.EventTags.NEW_VALUE) != null &&
                    event.getProperty(UIEvents.EventTags.ELEMENT) instanceof MHandledMenuItem item) {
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

    private static void patchSoftwareMenuIcon(@NotNull MHandledMenuItem item) {
        String commandId = item.getCommand() == null ? item.getElementId() : item.getCommand().getElementId();
        String iconURI = null;
        if (CheckForUpdateAction.P2_UPDATE_COMMAND.equals(commandId)) {
            iconURI = SOFTWARE_UPDATE_ICON_URI;
        } else if (CheckForUpdateAction.P2_INSTALL_COMMAND.equals(commandId)) {
            iconURI = SOFTWARE_INSTALL_ICON_URI;
        }
        if (iconURI != null && !iconURI.equals(item.getIconURI())) {
            item.setIconURI(iconURI);
        }
    }

    public static void hideUnavailableView(@NotNull Workbench workbench, @NotNull String viewId) {
        if (workbench.getViewRegistry().find(viewId) != null) {
            return;
        }
        EModelService modelService = workbench.getService(EModelService.class);
        if (modelService != null) {
            // restored views bypass the initial perspective layout
            for (MPlaceholder placeholder : modelService.findElements(workbench.getApplication(), viewId, MPlaceholder.class)) {
                placeholder.setToBeRendered(false);
            }
        }
    }

    /**
     * Checks whether the workbench model is missing any view
     * references available via the extension registry.
     * <p>
     * A missing view reference may cause the view to appear in a wrong
     * location in the workbench, as the workbench doesn't know where
     * it should be placed.
     * <p>
     * If this method returns {@code true}, it's advised to call {@link IWorkbenchPage#resetPerspective()}.
     *
     * @param workbench the workbench
     * @return {@code true} if the perspective must be reset, {@code false} otherwise
     */
    public static boolean needsPerspectiveReset(@NotNull Workbench workbench) {
        EModelService modelService = workbench.getService(EModelService.class);
        if (modelService == null) {
            return false;
        }

        // Collect all view placeholders the model knows about
        Set<String> placeholders = modelService.findElements(workbench.getApplication(), null, MPlaceholder.class).stream()
            .map(MApplicationElement::getElementId)
            .collect(Collectors.toSet());

        // Collect a set of registered views via perspective extensions contributed by DBeaver
        Set<String> views = getExtensions(PlatformUI.PLUGIN_ID, IWorkbenchRegistryConstants.PL_PERSPECTIVE_EXTENSIONS)
            .filter(WorkbenchPatcher::isContributedByDBeaver)
            // extension.forEach(perspectiveExtension)
            .map(IExtension::getConfigurationElements).flatMap(Stream::of)
            .filter(e -> e.getName().equals(IWorkbenchRegistryConstants.TAG_PERSPECTIVE_EXTENSION))
            // perspectiveExtension.forEach(view)
            .map(IConfigurationElement::getChildren).flatMap(Stream::of)
            .filter(e -> e.getName().equals(IWorkbenchRegistryConstants.TAG_VIEW))
            // view.id
            .map(x -> x.getAttribute(IWorkbenchRegistryConstants.ATT_ID))
            .collect(Collectors.toSet());

        return !placeholders.containsAll(views);
    }

    /**
     * Removes the SWT.ZoomChanged listener that Eclipse's {@code WorkbenchWindow}
     * registers to prompt the user for a restart whenever the primary monitor's
     * zoom factor changes.
     * <p>
     * On Linux (X11 and Wayland) and macOS, SWT cannot rescale at runtime, so the
     * prompt is never useful — restarting does not change how the UI is rendered.
     * Worse, moving the window between monitors with different scaling factors
     * triggers spurious {@code SWT.ZoomChanged} events, making the dialog appear
     * repeatedly. See dbeaver/dbeaver#22951.
     * <p>
     * The listener is a lambda declared in {@code org.eclipse.ui.internal.WorkbenchWindow};
     * lambdas carry their declaring class name, which is what we match on.
     *
     * @param shell the window shell whose listener should be removed
     */
    public static void removeZoomRestartPrompt(@NotNull Shell shell) {
        Listener[] listeners = shell.getListeners(SWT.ZoomChanged);
        int removed = 0;
        for (Listener listener : listeners) {
            if (listener.getClass().getName().startsWith("org.eclipse.ui.internal.WorkbenchWindow")) {
                shell.removeListener(SWT.ZoomChanged, listener);
                removed++;
            }
        }
        if (removed == 0) {
            log.debug("No Eclipse zoom-restart listener found on shell; API may have changed");
        }
    }

    /**
     * Patches the {@code workbench.xmi} file, updating contributed view icons
     * and fixed editor icons. Valid database-node editor icons are input-specific
     * and must be preserved; missing resources are repaired.
     * <p>
     * Does not update the file if no changes were made.
     *
     * @param instance workbench location
     */
    public static void patchWorkbenchXmi(@NotNull Location instance) {
        Path path = getWorkbenchSaveLocation(instance);
        if (path == null || !Files.exists(path)) {
            return;
        }

        try {
            patchWorkbenchXmi(path);
        } catch (Throwable e) {
            log.debug("Failed to patch workbench state file: " + path, e);
        }
    }

    private static void patchWorkbenchXmi(@NotNull Path workbenchXmi) throws Exception {
        Path nlFile = workbenchXmi.resolveSibling(NL_STATE_FILENAME);
        Properties localeState = new Properties();
        if (Files.isRegularFile(nlFile)) {
            try (var input = Files.newInputStream(nlFile)) {
                localeState.load(input);
            }
        }
        String locale = Platform.getNL();
        boolean localeChanged = !locale.equals(localeState.getProperty(NL_STATE_KEY));
        var parts = collectContributedParts();
        if (!localeChanged) {
            var checker = new PartIconChecker(parts);
            try (var input = Files.newInputStream(workbenchXmi)) {
                XMLUtils.newSecureSAXParserFactory().newSAXParser().parse(input, checker);
                return;
            } catch (SAXException e) {
                if (e != PartIconChecker.PATCH_REQUIRED) {
                    throw e;
                }
            }
        }

        var document = XMLUtils.parseDocument(workbenchXmi);
        Map<String, String> labels = new HashMap<>();
        Map<String, String> previousLabels = new HashMap<>();
        if (localeChanged) {
            getExtensions(PlatformUI.PLUGIN_ID, IWorkbenchRegistryConstants.PL_VIEWS)
                .map(IExtension::getConfigurationElements).flatMap(Stream::of)
                .filter(element -> element.getName().equals(IWorkbenchRegistryConstants.TAG_VIEW))
                .forEach(element -> labels.put(element.getAttribute("id"), element.getAttribute("name")));
            for (Element descriptor : XMLUtils.getChildElementList(document.getDocumentElement(), "descriptors")) {
                previousLabels.put(descriptor.getAttribute("elementId"), descriptor.getAttribute("label"));
            }
        }
        if (patchPartsRecursively(document, parts, labels, previousLabels)) {
            var transformerFactory = XMLUtils.newSecureTransformerFactory();
            var transformer = transformerFactory.newTransformer();
            transformer.setOutputProperty(OutputKeys.INDENT, "yes");
            transformer.setOutputProperty(OutputKeys.STANDALONE, "no");

            Path workbenchXmiPatch = workbenchXmi.resolveSibling(workbenchXmi.getFileName() + ".patch");

            // Write to a temporary file first
            try (OutputStream os = Files.newOutputStream(workbenchXmiPatch)) {
                var source = new DOMSource(document);
                var result = new StreamResult(os);

                transformer.transform(source, result);
            }

            // Then replace the original file with the patched one
            Files.move(workbenchXmiPatch, workbenchXmi, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }
        if (localeChanged) {
            // eclipse must see the new locale only after the saved labels have been updated
            localeState.setProperty(NL_STATE_KEY, locale);
            Path patch = workbenchXmi.resolveSibling(NL_STATE_FILENAME + ".patch");
            try {
                try (var output = Files.newOutputStream(patch)) {
                    localeState.store(output, "Eclipse last used NL locale");
                }
                Files.move(patch, nlFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(patch);
            }
        }
    }

    private static final class PartIconChecker extends DefaultHandler {
        // The first outdated icon ends the scan; the DOM pass will locate and update all outdated icons.
        private static final SAXException PATCH_REQUIRED = new SAXException("Workbench icon patch required");

        private final Map<String, PartDescriptor> parts;
        private int depth;
        private int editorDepth = -1;
        private String editorIcon;
        private boolean editorStateSeen;

        private PartIconChecker(Map<String, PartDescriptor> parts) {
            this.parts = parts;
        }

        @Override
        public void startElement(String uri, String localName, String qName, Attributes attributes) throws SAXException {
            depth++;
            if (depth == editorDepth + 1 && "persistedState".equals(qName) && !editorStateSeen) {
                editorStateSeen = true;
                if ("memento".equals(attributes.getValue("key"))) {
                    String value = attributes.getValue("value");
                    if (value != null) {
                        EditorState editor = extractCompatibilityEditorState(value);
                        checkIcon(editorIcon, editor == null ? null : editor.id(), editor != null && editor.hasInputIcon());
                    }
                }
            }

            String elementId = attributes.getValue("elementId");
            String icon = attributes.getValue("iconURI");
            if (elementId == null || icon == null) {
                return;
            }
            if (elementId.equals(CompatibilityEditor.MODEL_ELEMENT_ID)) {
                editorDepth = depth;
                editorIcon = icon;
                editorStateSeen = false;
            } else {
                checkIcon(icon, elementId, false);
            }
        }

        @Override
        public void endElement(String uri, String localName, String qName) {
            if (depth == editorDepth) {
                editorDepth = -1;
            }
            depth--;
        }

        private void checkIcon(
            @NotNull String oldIcon,
            @Nullable String elementId,
            boolean preserveInputIcon
        ) throws SAXException {
            PartDescriptor part = parts.get(elementId);
            if (part != null && part.needsIconPatch(oldIcon, preserveInputIcon)) {
                throw PATCH_REQUIRED;
            }
        }
    }

    private static boolean patchPartsRecursively(
        @NotNull Node node,
        @NotNull Map<String, PartDescriptor> parts,
        @NotNull Map<String, String> labels,
        @NotNull Map<String, String> previousLabels
    ) {
        NodeList children = node.getChildNodes();
        boolean modified = false;

        for (int i = 0; i < children.getLength(); i++) {
            if (!(children.item(i) instanceof Element child)) {
                continue;
            }

            if (child.hasAttribute("elementId") && child.hasAttribute("iconURI")) {
                Attr iconURI = child.getAttributeNode("iconURI");
                String elementId = child.getAttribute("elementId");
                boolean preserveInputIcon = false;

                if (elementId.equals(CompatibilityEditor.MODEL_ELEMENT_ID)) {
                    // CompatibilityEditor is not an editor itself
                    // See org.eclipse.ui.internal.WorkbenchPage.createEditorReferenceForPart
                    EditorState editor = extractCompatibilityEditorState(child);
                    elementId = editor == null ? null : editor.id();
                    preserveInputIcon = editor != null && editor.hasInputIcon();
                }

                PartDescriptor part = parts.get(elementId);
                if (part != null && part.needsIconPatch(iconURI.getNodeValue(), preserveInputIcon)) {
                    log.debug("Replacing unavailable or outdated icon '" + iconURI.getNodeValue() +
                        "' for part '" + part.id() + "' with '" + part.icon() + "'");
                    iconURI.setNodeValue(part.icon());
                    modified = true;
                }
            }

            if (CompatibilityPart.COMPATIBILITY_VIEW_URI.equals(child.getAttribute("contributionURI"))) {
                String[] viewIds = child.getAttribute("elementId").split(":", 2);
                String viewId = viewIds[0];
                String label = labels.get(viewId);
                String oldLabel = child.getAttribute("label");
                String previousLabel = previousLabels.get(viewId);
                // secondary browsers and dashboards use object names even when they match the default view title
                boolean objectTitle = viewIds.length > 1 &&
                    (DatabaseBrowserView.VIEW_ID.equals(viewId) || DASHBOARD_VIEW_ID.equals(viewId));
                boolean defaultLabel = !objectTitle &&
                    (child.getTagName().equals("descriptors") || previousLabel == null || previousLabel.equals(oldLabel));
                if (label != null && defaultLabel && !label.equals(oldLabel)) {
                    child.setAttribute("label", label);
                    if (child.hasAttribute("tooltip") && oldLabel.equals(child.getAttribute("tooltip"))) {
                        child.setAttribute("tooltip", label);
                    }
                    modified = true;
                }
            }
            modified |= patchPartsRecursively(child, parts, labels, previousLabels);
        }

        return modified;
    }

    @Nullable
    private static EditorState extractCompatibilityEditorState(@NotNull Element element) {
        // For explanation behind this logic, see org.eclipse.ui.internal.EditorReference#EditorReference

        Element persistedState = XMLUtils.getChildElement(element, "persistedState");
        if (persistedState == null) {
            return null;
        }

        String key = persistedState.getAttribute("key");
        String value = persistedState.getAttribute("value");
        if (!"memento".equals(key)) {
            return null;
        }

        return extractCompatibilityEditorState(value);
    }

    @Nullable
    private static EditorState extractCompatibilityEditorState(@NotNull String value) {
        try {
            var memento = XMLUtils.parseDocument(new StringReader(value));
            var editor = memento.getDocumentElement();
            if (editor.getTagName().equals("editor") && editor.hasAttribute("id")) {
                Element input = XMLUtils.getChildElement(editor, "input");
                boolean hasInputIcon = input != null &&
                    DatabaseEditorInputFactory.ID_FACTORY.equals(input.getAttribute("factoryID"));
                return new EditorState(editor.getAttribute("id"), hasInputIcon);
            }
        } catch (XMLException e) {
            log.debug("Error parsing editor memento", e);
        }

        return null;
    }

    private record EditorState(@NotNull String id, boolean hasInputIcon) {
    }

    @NotNull
    private static Map<String, PartDescriptor> collectContributedParts() {
        var views = getExtensions(PlatformUI.PLUGIN_ID, IWorkbenchRegistryConstants.PL_VIEWS)
            .map(IExtension::getConfigurationElements).flatMap(Stream::of)
            .filter(e -> e.getName().equals("view") && e.getAttribute("icon") != null)
            // These views are patched in the workbench model; compatibility views may restore their original icons on save.
            .filter(e -> !IActionConstants.LOG_VIEW_ID.equals(e.getAttribute("id")) &&
                !IActionConstants.DEBUG_VIEW_ID.equals(e.getAttribute("id")))
            .map(PartDescriptor::of)
            .toList();

        var editors = getExtensions(PlatformUI.PLUGIN_ID, IWorkbenchRegistryConstants.PL_EDITOR)
            .map(IExtension::getConfigurationElements).flatMap(Stream::of)
            .filter(e -> e.getName().equals("editor") && e.getAttribute("icon") != null)
            .map(PartDescriptor::of)
            .toList();

        return Stream.concat(views.stream(), editors.stream())
            .collect(Collectors.toMap(
                PartDescriptor::id,
                Function.identity(),
                (a, b) -> b
            ));
    }

    @Nullable
    private static Path getWorkbenchSaveLocation(@NotNull Location instance) {
        try {
            var path = RuntimeUtils.getLocalPathFromURL(instance.getURL());
            return path.resolve(".metadata/.plugins/org.eclipse.e4.workbench/workbench.xmi"); //$NON-NLS-1$
        } catch (IOException e) {
            log.error("Unable to resolve workbench save location: " + instance.getURL(), e);
            return null;
        }
    }

    @NotNull
    private static Stream<IExtension> getExtensions(@NotNull String namespace, @NotNull String extensionPointName) {
        IExtensionRegistry registry = Platform.getExtensionRegistry();
        IExtensionPoint point = registry.getExtensionPoint(namespace, extensionPointName);
        return Arrays.stream(point.getExtensions());
    }

    private static boolean isContributedByDBeaver(@NotNull IExtension extension) {
        String contributor = extension.getContributor().getName();
        return contributor.startsWith("org.jkiss.dbeaver") || contributor.startsWith("com.dbeaver");
    }

    private static final class PartDescriptor {
        private final IConfigurationElement element;
        private final String id;
        private String icon;

        private PartDescriptor(@NotNull IConfigurationElement element) {
            this.element = element;
            this.id = element.getAttribute("id");
        }

        @NotNull
        static PartDescriptor of(@NotNull IConfigurationElement element) {
            return new PartDescriptor(element);
        }

        @NotNull
        String id() {
            return id;
        }

        boolean needsIconPatch(@NotNull String oldIcon, boolean preserveInputIcon) {
            // Preserve cached database-node icons; fixed editor icons still follow their contribution.
            if (preserveInputIcon && "editor".equals(element.getName()) && DBeaverIcons.isImageAvailable(oldIcon)) {
                return false;
            }
            return !oldIcon.equals(icon());
        }

        @NotNull
        String icon() {
            // Resolving an icon may search bundle resources; do it only for parts found in the workbench state.
            if (icon == null) {
                icon = MenuHelper.getIconURI(element, IWorkbenchRegistryConstants.ATT_ICON);
            }
            return icon;
        }
    }
}
