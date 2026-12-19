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
package org.jkiss.dbeaver.ui;

import org.eclipse.core.runtime.IAdaptable;
import org.eclipse.e4.core.services.events.IEventBroker;
import org.eclipse.e4.ui.css.swt.theme.IThemeEngine;
import org.eclipse.e4.ui.model.application.MApplication;
import org.eclipse.e4.ui.model.application.ui.MElementContainer;
import org.eclipse.e4.ui.model.application.ui.MUIElement;
import org.eclipse.e4.ui.model.application.ui.MUILabel;
import org.eclipse.e4.ui.model.application.ui.basic.MPart;
import org.eclipse.e4.ui.model.application.ui.basic.MTrimBar;
import org.eclipse.e4.ui.model.application.ui.basic.MTrimmedWindow;
import org.eclipse.e4.ui.model.application.ui.basic.MWindow;
import org.eclipse.e4.ui.workbench.IPresentationEngine;
import org.eclipse.jface.action.ActionContributionItem;
import org.eclipse.jface.action.SubContributionItem;
import org.eclipse.jface.preference.IPreferenceStore;
import org.eclipse.jface.preference.PreferenceConverter;
import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.util.IPropertyChangeListener;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CLabel;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;
import org.eclipse.swt.widgets.Tree;
import org.eclipse.swt.widgets.TreeItem;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchPart;
import org.eclipse.ui.IWorkbenchPartReference;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.internal.WorkbenchPlugin;
import org.eclipse.ui.internal.themes.WorkbenchThemeManager;
import org.eclipse.ui.internal.util.PrefUtil;
import org.eclipse.ui.menus.CommandContributionItem;
import org.eclipse.ui.themes.IThemeManager;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.ui.controls.VerticalButton;
import org.jkiss.dbeaver.utils.RuntimeUtils;
import org.osgi.service.event.EventHandler;

import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * Keeps the icon palette in sync with the theme. Icons are themed when they are created, so a palette change
 * renders the trim bars again and replaces the icons of open views and editors.
 */
public final class IconThemeManager {
    private static final String MENU_BAR_SHOW_LISTENER = IconThemeManager.class.getName() + ".menuBarShowListener";
    private static final String E4_MODEL_ELEMENT = "modelElement";
    static final List<String> ICON_COLOR_IDS = List.of(
        BaseThemeSettings.ICON_DEFAULT,
        BaseThemeSettings.ICON_SECONDARY,
        BaseThemeSettings.ICON_ACCENT,
        BaseThemeSettings.ICON_TIP,
        BaseThemeSettings.ICON_ATTENTION,
        BaseThemeSettings.ICON_POSITIVE,
        BaseThemeSettings.ICON_IMPORTANT,
        BaseThemeSettings.ICON_DANGER,
        BaseThemeSettings.ICON_BACKGROUND);
    private static final Map<Image, DBPImage> trackedImages = Collections.synchronizedMap(new WeakHashMap<>());
    private static final AtomicBoolean initializationPending = new AtomicBoolean();
    private static volatile Map<String, String> palette = Map.of();
    private static volatile boolean initialized;
    private static boolean renderPending;

    private IconThemeManager() {
    }

    static void initialize() {
        if (initialized || !PlatformUI.isWorkbenchRunning()) {
            return;
        }
        Display display = PlatformUI.getWorkbench().getDisplay();
        if (display.isDisposed()) {
            return;
        }
        if (Display.getCurrent() != display) {
            if (initializationPending.compareAndSet(false, true)) {
                display.asyncExec(() -> {
                    initializationPending.set(false);
                    initialize();
                });
            }
            return;
        }
        initialized = true;
        updateColorDefaults();
        updatePalette();
        IEventBroker broker = PlatformUI.getWorkbench().getService(IEventBroker.class);
        EventHandler themeListener = event -> paletteChanged(display);
        EventHandler registryListener = event -> {
            updateColorDefaults();
            paletteChanged(display);
        };
        if (broker != null) {
            broker.subscribe(IThemeEngine.Events.THEME_CHANGED, themeListener);
            broker.subscribe(WorkbenchThemeManager.Events.THEME_REGISTRY_RESTYLED, registryListener);
        }
        IPropertyChangeListener colorListener = event -> {
            if (event.getProperty().startsWith("org.jkiss.dbeaver.ui.icons.")
                || IThemeManager.CHANGE_CURRENT_THEME.equals(event.getProperty())) {
                paletteChanged(display);
            }
        };
        var themeManager = PlatformUI.getWorkbench().getThemeManager();
        themeManager.addPropertyChangeListener(colorListener);
        // Cocoa draws the menu bar in the system appearance, which can differ from the workbench theme.
        Listener showListener = event -> {
            if (event.widget instanceof Menu menu && RuntimeUtils.isMacOS() && isMenuBar(menu)
                && menu.getData(MENU_BAR_SHOW_LISTENER) == null) {
                // Cocoa opens a native tracking loop. Apply the palette to lazy contributions before Show returns.
                menu.addListener(SWT.Show, e -> refreshMenu(menu));
                menu.setData(MENU_BAR_SHOW_LISTENER, Boolean.TRUE);
            }
        };
        display.addFilter(SWT.Show, showListener);
        display.disposeExec(() -> {
            if (broker != null) {
                broker.unsubscribe(themeListener);
                broker.unsubscribe(registryListener);
            }
            themeManager.removePropertyChangeListener(colorListener);
            display.removeFilter(SWT.Show, showListener);
            DBeaverIcons.disposeCachedImages();
            trackedImages.clear();
            initialized = false;
        });
    }

    @NotNull
    static Map<String, String> getPalette() {
        return palette;
    }

    static void trackImage(@NotNull Image image, @NotNull DBPImage icon) {
        trackedImages.put(image, icon);
    }

    private static void updatePalette() {
        palette = readPalette(UIUtils.getColorRegistry()::getRGB);
    }

    private static void updateColorDefaults() {
        var registry = WorkbenchPlugin.getDefault().getThemeRegistry();
        updateColorDefaults(PrefUtil.getInternalPreferenceStore(), colorId -> {
            var definition = registry.findColor(colorId);
            return definition == null ? null : definition.getValue();
        });
    }

    private static void updateColorDefaults(
        @NotNull IPreferenceStore store,
        @NotNull Function<String, RGB> defaultLookup
    ) {
        // Colors and Fonts resets use the unqualified preference default, not the CSS theme's registry value.
        // Use the styled definition rather than the live color, which may contain a user's override.
        for (String colorId : ICON_COLOR_IDS) {
            RGB color = defaultLookup.apply(colorId);
            if (color != null) {
                PreferenceConverter.setDefault(store, colorId, color);
            }
        }
    }

    @NotNull
    static Map<String, String> readPalette(@NotNull Function<String, RGB> colorLookup) {
        Map<String, String> colors = new LinkedHashMap<>();
        for (String colorId : ICON_COLOR_IDS) {
            putColor(colors, colorLookup, colorId + ".source", colorId);
        }
        // Older type icons used variants of Accent, also defined in the registry.
        putColor(colors, colorLookup, BaseThemeSettings.ICON_ACCENT + ".source.type", BaseThemeSettings.ICON_ACCENT);
        putColor(colors, colorLookup, BaseThemeSettings.ICON_ACCENT + ".source.unknown", BaseThemeSettings.ICON_ACCENT);
        putColor(colors, colorLookup, BaseThemeSettings.ICON_ACCENT + ".source.legacy", BaseThemeSettings.ICON_ACCENT);
        return Collections.unmodifiableMap(colors);
    }

    private static void putColor(
        @NotNull Map<String, String> colors,
        @NotNull Function<String, RGB> colorLookup,
        @NotNull String sourceId,
        @NotNull String targetId
    ) {
        RGB source = colorLookup.apply(sourceId);
        RGB target = colorLookup.apply(targetId);
        if (source != null && target != null) {
            colors.put(SVGUtils.toHex(source), SVGUtils.toHex(target));
        }
    }

    private static void paletteChanged(@NotNull Display display) {
        if (display.isDisposed()) {
            return;
        }
        if (Display.getCurrent() != display) {
            display.asyncExec(() -> paletteChanged(display));
            return;
        }
        Map<String, String> previous = palette;
        updatePalette();
        if (!previous.equals(palette) && !renderPending) {
            renderPending = true;
            display.asyncExec(() -> applyPalette(display));
        }
    }

    /**
     * Renders the trim bars again, so their icons are loaded in the new palette, and replaces the icons of open parts,
     * which keep their state such as result sets, running queries and tree expansion.
     */
    private static void applyPalette(@NotNull Display display) {
        if (display.isDisposed() || !PlatformUI.isWorkbenchRunning()) {
            renderPending = false;
            return;
        }
        // Rendering parts again under an open dialog, such as the preference dialog, can dispose its parent.
        boolean modal = Arrays.stream(display.getShells()).anyMatch(shell -> !shell.isDisposed() && shell.isVisible()
            && (shell.getStyle() & (SWT.APPLICATION_MODAL | SWT.PRIMARY_MODAL | SWT.SYSTEM_MODAL)) != 0);
        if (modal) {
            display.timerExec(500, () -> applyPalette(display));
            return;
        }
        renderPending = false;
        IWorkbench workbench = PlatformUI.getWorkbench();
        MApplication application = workbench.getService(MApplication.class);
        for (MWindow window : List.copyOf(application.getChildren())) {
            if (window.getWidget() == null) {
                continue;
            }
            // Trim bars hold no session state, and their command icons are loaded again in the new palette.
            if (window instanceof MTrimmedWindow trimmedWindow) {
                for (MTrimBar trimBar : List.copyOf(trimmedWindow.getTrimBars())) {
                    if (trimBar.getWidget() != null) {
                        renderAgain(trimBar);
                    }
                }
            }
            if (window.getWidget() instanceof Shell shell) {
                refreshShellImages(shell);
            }
        }
        for (IWorkbenchWindow window : workbench.getWorkbenchWindows()) {
            for (IWorkbenchPage page : window.getPages()) {
                List<IWorkbenchPartReference> references = new ArrayList<>(List.of(page.getViewReferences()));
                references.addAll(List.of(page.getEditorReferences()));
                for (IWorkbenchPartReference reference : references) {
                    IWorkbenchPart workbenchPart = reference.getPart(false);
                    if (workbenchPart == null) {
                        continue;
                    }
                    if (workbenchPart instanceof IIconThemeAware aware) {
                        aware.refreshIcons();
                    }
                    MPart part = workbenchPart.getSite().getService(MPart.class);
                    if (part != null && part.getWidget() instanceof Control control) {
                        refreshControl(control);
                        refreshPartTab(part, control);
                    }
                }
            }
            if (window.getShell().getMenuBar() != null) {
                refreshMenu(window.getShell().getMenuBar());
            }
        }
    }

    private static void renderAgain(@NotNull MUIElement element) {
        MElementContainer<MUIElement> parent = element.getParent();
        MUIElement selected = parent == null ? null : parent.getSelectedElement();
        element.setToBeRendered(false);
        element.setToBeRendered(true);
        if (parent != null && selected != null && selected.isToBeRendered()) {
            parent.setSelectedElement(selected);
        }
    }

    private static void refreshShellImages(@NotNull Shell shell) {
        Image[] images = shell.getImages();
        boolean changed = false;
        for (int i = 0; i < images.length; i++) {
            Image image = refreshedImage(images[i]);
            changed |= image != images[i];
            images[i] = image;
        }
        if (changed) {
            shell.setImages(images);
        }
    }

    private static void refreshPartTab(@NotNull MPart part, @NotNull Control control) {
        for (Composite parent = control.getParent(); parent != null; parent = parent.getParent()) {
            if (parent instanceof CTabFolder folder) {
                for (CTabItem item : folder.getItems()) {
                    if (item.getData(E4_MODEL_ELEMENT) == part) {
                        Image image = refreshedImage(item.getImage());
                        if (image != item.getImage()) {
                            item.setImage(image);
                            part.getTransientData().put(IPresentationEngine.OVERRIDE_ICON_IMAGE_KEY, image);
                        }
                    }
                }
                return;
            }
        }
    }

    /**
     * Replaces the icons inside a part that stays open across a palette change.
     */
    private static void refreshControl(@NotNull Control control) {
        if (control.isDisposed()) {
            return;
        }
        switch (control) {
            case Label label when isTracked(label.getImage()) -> label.setImage(refreshedImage(label.getImage()));
            case Button button when isTracked(button.getImage()) -> button.setImage(refreshedImage(button.getImage()));
            case VerticalButton button when isTracked(button.getImage()) -> button.setImage(refreshedImage(button.getImage()));
            case CLabel label when isTracked(label.getImage()) -> label.setImage(refreshedImage(label.getImage()));
            case ToolBar toolbar -> {
                for (ToolItem item : toolbar.getItems()) {
                    Image image = refreshedToolImage(item);
                    if (image != item.getImage()) {
                        item.setImage(image);
                        // Let SWT derive the disabled image from the new one.
                        item.setDisabledImage(null);
                    }
                }
            }
            case CTabFolder folder -> {
                for (CTabItem item : folder.getItems()) {
                    if (isTracked(item.getImage())) {
                        item.setImage(refreshedImage(item.getImage()));
                    }
                }
            }
            case Tree tree -> {
                // Do not enumerate virtual items: getItems() can materialize an entire result set.
                for (TreeItem item : (tree.getStyle() & SWT.VIRTUAL) == 0 ? tree.getItems() : new TreeItem[0]) {
                    refreshTreeItem(item, Math.max(1, tree.getColumnCount()));
                }
                tree.redraw();
            }
            case Table table when (table.getStyle() & SWT.VIRTUAL) == 0 -> {
                for (TableItem item : table.getItems()) {
                    for (int index = 0; index < Math.max(1, table.getColumnCount()); index++) {
                        if (isTracked(item.getImage(index))) {
                            item.setImage(index, refreshedImage(item.getImage(index)));
                        }
                    }
                }
            }
            default -> {
            }
        }
        if (control instanceof Composite composite) {
            for (Control child : composite.getChildren()) {
                refreshControl(child);
            }
        }
    }

    @Nullable
    private static Image refreshedToolImage(@NotNull ToolItem item) {
        Image image = refreshedImage(item.getImage());
        if (image != item.getImage()) {
            return image;
        }
        // Command icons are loaded by Eclipse, not by DBeaverIcons, so look them up by their contribution.
        Object contribution = item.getData();
        while (contribution instanceof SubContributionItem sub) {
            contribution = sub.getInnerItem();
        }
        String location = null;
        if (contribution instanceof ActionContributionItem actionItem) {
            location = getIconLocation(actionItem.getAction().getImageDescriptor());
        } else if (contribution instanceof CommandContributionItem commandItem) {
            location = getIconLocation(commandItem.getData().icon);
        }
        Image themed = SVGUtils.isThemeableSvg(location) ? DBeaverIcons.getImageByLocation(location) : null;
        return themed == null ? image : themed;
    }

    private static void refreshTreeItem(@NotNull TreeItem item, int columns) {
        for (int index = 0; index < columns; index++) {
            if (isTracked(item.getImage(index))) {
                item.setImage(index, refreshedImage(item.getImage(index)));
            }
        }
        for (TreeItem child : item.getItems()) {
            refreshTreeItem(child, columns);
        }
    }

    private static boolean isTracked(@Nullable Image image) {
        return image != null && trackedImages.containsKey(image);
    }

    @Nullable
    private static Image refreshedImage(@Nullable Image image) {
        if (image == null || image.isDisposed()) {
            return image;
        }
        DBPImage icon = trackedImages.get(image);
        return icon == null ? image : DBeaverIcons.getImage(icon);
    }

    @Nullable
    private static String getMenuItemIconLocation(@NotNull MenuItem item) {
        if (item.getData(E4_MODEL_ELEMENT) instanceof MUILabel label && label.getIconURI() != null) {
            return label.getIconURI();
        }
        Object contribution = item.getData();
        while (contribution instanceof SubContributionItem sub) {
            contribution = sub.getInnerItem();
        }
        if (contribution instanceof ActionContributionItem actionItem) {
            var action = actionItem.getAction();
            ImageDescriptor descriptor = action.getHoverImageDescriptor();
            return getIconLocation(descriptor == null ? action.getImageDescriptor() : descriptor);
        }
        if (contribution instanceof CommandContributionItem commandItem) {
            return getIconLocation(commandItem.getData().icon);
        }
        return null;
    }

    @Nullable
    private static String getIconLocation(@Nullable ImageDescriptor descriptor) {
        // URL descriptors expose the source without rasterizing or allocating an SWT image.
        // Leave opaque/custom descriptors alone so their artwork and overlays are preserved.
        if (descriptor instanceof IAdaptable adaptable) {
            URL url = adaptable.getAdapter(URL.class);
            if (url != null) {
                return ThemedIconURLModifier.originalLocation(url.toExternalForm());
            }
        }
        return null;
    }

    private static void refreshMenu(@Nullable Menu menu) {
        if (menu == null || menu.isDisposed()) {
            return;
        }
        Map<String, String> menuPalette = getMenuBarPalette(menu);
        for (MenuItem item : menu.getItems()) {
            refreshMenuItemIcon(item, menuPalette);
            refreshMenu(item.getMenu());
        }
    }

    public static void refreshMenuItemIcon(@NotNull MenuItem item) {
        refreshMenuItemIcon(item, getMenuBarPalette(item.getParent()));
    }

    private static void refreshMenuItemIcon(@NotNull MenuItem item, @Nullable Map<String, String> menuPalette) {
        Image image = item.getImage();
        if (image == null || image.isDisposed()) {
            return;
        }
        DBPImage icon = trackedImages.get(image);
        if (icon == null) {
            String location = getMenuItemIconLocation(item);
            icon = SVGUtils.isThemeableSvg(location) ? new DBIcon(location) : null;
        }
        if (icon instanceof DBIcon dbIcon) {
            Image themed = menuPalette == null ? DBeaverIcons.getImage(dbIcon) : menuBarImage(dbIcon, menuPalette, image);
            if (themed != image) {
                item.setImage(themed);
            }
        }
    }

    /**
     * Returns the icon palette of the system appearance for the macOS menu bar, which Cocoa always
     * draws in the system appearance, or {@code null} if the workbench palette matches it.
     */
    @Nullable
    private static Map<String, String> getMenuBarPalette(@NotNull Menu menu) {
        if (!RuntimeUtils.isMacOS() || !isMenuBar(menu)) {
            return null;
        }
        boolean systemDark = Display.isSystemDarkTheme();
        if (systemDark == UIStyles.isDarkTheme()) {
            return null;
        }
        Map<String, RGB> variant = UIStyles.getStylesheetIconColors(systemDark);
        if (variant.isEmpty()) {
            return null;
        }
        var registry = UIUtils.getColorRegistry();
        return readPalette(id -> variant.containsKey(id) ? variant.get(id) : registry.getRGB(id));
    }

    private static boolean isMenuBar(@NotNull Menu menu) {
        while (menu.getParentMenu() != null) {
            menu = menu.getParentMenu();
        }
        return (menu.getStyle() & SWT.BAR) != 0;
    }

    @NotNull
    private static Image menuBarImage(
        @NotNull DBIcon icon,
        @NotNull Map<String, String> menuPalette,
        @NotNull Image fallback
    ) {
        var registry = JFaceResources.getImageRegistry();
        String key = IconThemeManager.class.getName() + ".menuBar:" + icon.getLocation() + menuPalette;
        Image image = registry.get(key);
        if (image != null) {
            return image;
        }
        try {
            image = SVGUtils.createThemedDescriptor(icon.getLocation(), () -> menuPalette).createImage(false);
            if (image != null) {
                registry.put(key, image);
                trackImage(image, icon);
                return image;
            }
        } catch (IOException e) {
            Log.getLog(IconThemeManager.class).debug("Cannot load menu bar icon " + icon.getLocation(), e);
        }
        return fallback;
    }
}
