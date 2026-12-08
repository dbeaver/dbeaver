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
import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Device;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.widgets.Display;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBIconComposite;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.utils.ResourceUtils;

import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * DBeaverIcons
 */
public class DBeaverIcons {
    private static final Log log = Log.getLog(DBeaverIcons.class);

    private static class IconDescriptor {
        @NotNull
        String id;
        @Nullable
        Image image;
        @NotNull
        ImageDescriptor imageDescriptor;

        IconDescriptor(@NotNull String id, @NotNull ImageDescriptor imageDescriptor) {
            this.id = id;
            this.imageDescriptor = imageDescriptor;
        }

        @Nullable
        Image getImage() {
            if (image == null || image.isDisposed()) {
                // Descriptor lookup must not allocate native resources or rasterize SVGs.
                // Image creation remains on the requesting display thread.
                if (Display.getCurrent() == null) {
                    SWT.error(SWT.ERROR_THREAD_INVALID_ACCESS);
                }
                image = imageDescriptor.createImage(imageDescriptor instanceof OverlayImageDescriptor);
            }
            return image;
        }

        IconDescriptor(@NotNull String id, @NotNull Image image, @NotNull ImageDescriptor imageDescriptor) {
            this.id = id;
            this.image = image;
            this.imageDescriptor = imageDescriptor;
        }
    }

    // Reuse palette variants when switching back. Images can also be retained by owner-drawn controls,
    // so do not dispose a previous palette's images while the display is alive.
    private static final Map<String, IconDescriptor> imageMap = new ConcurrentHashMap<>();
    private static final Map<String, IconDescriptor> compositeMap = new ConcurrentHashMap<>();

    @NotNull
    public static Image getImage(@Nullable DBPImage image) {
        return getIconDescriptor(image, true, null).getImage();
    }

    @NotNull
    public static Image getImage(@Nullable DBPImage image, boolean useCache) {
        return getIconDescriptor(image, useCache, null).getImage();
    }

    @NotNull
    static Image getImage(@NotNull DBPImage image, @NotNull Map<String, String> palette) {
        return getIconDescriptor(image, true, palette).getImage();
    }

    @Nullable
    public static Image getImageByLocation(@NotNull String iconLocation) {
        IconDescriptor icon = getIconByLocation(iconLocation, null);
        if (icon == null) {
            return null;
        }
        return icon.getImage();
    }

    @NotNull
    public static ImageDescriptor getImageDescriptor(@Nullable DBPImage image) {
        return getIconDescriptor(image, true, null).imageDescriptor;
    }

    @Nullable
    static ImageDescriptor themeDescriptor(@Nullable ImageDescriptor descriptor) {
        if (descriptor instanceof IAdaptable adaptable) {
            DBPImage icon = adaptable.getAdapter(DBPImage.class);
            if (icon != null) {
                return getImageDescriptor(icon);
            }
            URL url = adaptable.getAdapter(URL.class);
            if (url != null && SVGUtils.isThemeableSvg(url.toExternalForm())) {
                return getImageDescriptor(new DBIcon(url.toExternalForm()));
            }
        }
        return descriptor;
    }

    public static boolean isImageAvailable(@Nullable String location) {
        return ResourceUtils.isLocalResourceAvailable(location);
    }

    @NotNull
    private static IconDescriptor getIconDescriptor(
        @Nullable DBPImage image, boolean useCache, @Nullable Map<String, String> fixedPalette
    ) {
        switch (image) {
            case null -> {
                return getIconDescriptor(DBIcon.TYPE_UNKNOWN, useCache, fixedPalette);
            }
            case DBIconBinary ib -> {
                return new IconDescriptor(
                    "[" + image.getLocation() + "]",
                    ib.getImage(),
                    ib.getImageDescriptor()
                );
            }
            case DBIconComposite ic -> {
                IconDescriptor icon = getIconDescriptor(ic.getMain(), useCache, fixedPalette);
                return getCompositeIcon(icon, ic, useCache, fixedPalette);
            }
            case DBIcon ic -> {
                IconDescriptor icon = getIconByLocation(image.getLocation(), fixedPalette);
                if (icon == null) {
                    log.error("Image '" + image.getLocation() + "' not found");
                    return getIconDescriptor(DBIcon.TYPE_UNKNOWN, useCache, fixedPalette);
                } else {
                    return icon;
                }
            }
            default -> {
                log.error("Unexpected image of type " + image.getClass());
                return getIconDescriptor(DBIcon.TYPE_UNKNOWN, useCache, fixedPalette);
            }
        }
    }

    @NotNull
    private static IconDescriptor getCompositeIcon(
        @NotNull IconDescriptor mainIcon,
        @NotNull DBIconComposite image,
        boolean useCache,
        @Nullable Map<String, String> fixedPalette
    ) {
        if (!image.hasOverlays()) {
            return mainIcon;
        }
        String compositeId = mainIcon.id + "^" + paletteKey(fixedPalette) + "^" +
            (image.getTopLeft() == null ? "" : image.getTopLeft().getLocation()) + "^" +
            (image.getTopRight() == null ? "" : image.getTopRight().getLocation()) + "^" +
            (image.getBottomLeft() == null ? "" : image.getBottomLeft().getLocation()) + "^" +
            (image.getBottomRight() == null ? "" : image.getBottomRight().getLocation());
        IconDescriptor icon = useCache ? compositeMap.get(compositeId) : null;
        if (icon == null) {
            OverlayImageDescriptor ovrImage = new OverlayImageDescriptor(mainIcon.imageDescriptor);
            if (image.getTopLeft() != null) {
                ovrImage.setTopLeft(accumulateDecorations(image, DBIconComposite::getTopLeft, fixedPalette));
            }
            if (image.getTopRight() != null) {
                ovrImage.setTopRight(accumulateDecorations(image, DBIconComposite::getTopRight, fixedPalette));
            }
            if (image.getBottomLeft() != null) {
                ovrImage.setBottomLeft(accumulateDecorations(image, DBIconComposite::getBottomLeft, fixedPalette));
            }
            if (image.getBottomRight() != null) {
                ovrImage.setBottomRight(accumulateDecorations(image, DBIconComposite::getBottomRight, fixedPalette));
            }
            icon = new IconDescriptor(compositeId, trackImages(image, ovrImage, fixedPalette));
            if (useCache) {
                compositeMap.put(compositeId, icon);
            }
        }
        return icon;
    }

    @NotNull
    private static ImageDescriptor[] accumulateDecorations(
        @NotNull DBIconComposite image,
        @NotNull Function<DBIconComposite, DBPImage> map,
        @Nullable Map<String, String> fixedPalette
    ) {
        DBPImage base = image.getMain();
        if (base instanceof DBIconComposite ic) {
            List<ImageDescriptor> decorations = new ArrayList<>();
            decorations.add(getIconDescriptor(map.apply(image), true, fixedPalette).imageDescriptor);
            do {
                image = ic;
                decorations.add(getIconDescriptor(map.apply(image), true, fixedPalette).imageDescriptor);
                base = image.getMain();
            } while (base instanceof DBIconComposite);
            return decorations.toArray(ImageDescriptor[]::new);
        } else {
            return new ImageDescriptor[]{getIconDescriptor(map.apply(image), true, fixedPalette).imageDescriptor};
        }
    }

    @NotNull
    private static String paletteKey(@Nullable Map<String, String> fixedPalette) {
        // Workbench descriptors follow future theme changes. Menu variants retain their own colors at every zoom.
        return fixedPalette == null ? IconThemeManager.getPalette().toString() : "fixed:" + fixedPalette;
    }

    @Nullable
    private static IconDescriptor getIconByLocation(@NotNull String location, @Nullable Map<String, String> fixedPalette) {
        IconThemeManager.initialize();
        boolean themeable = SVGUtils.isThemeableSvg(location);
        String key = themeable ? location + "#" + paletteKey(fixedPalette) : location;
        IconDescriptor icon = imageMap.get(key);
        if (icon == null) {
            try {
                ImageDescriptor imageDescriptor = themeable
                    ? trackImages(new DBIcon(location), SVGUtils.createThemedDescriptor(location,
                        fixedPalette == null ? IconThemeManager::getPalette : () -> fixedPalette), fixedPalette)
                    : ImageDescriptor.createFromURL(URI.create(location).toURL());
                icon = new IconDescriptor(key, imageDescriptor);
                imageMap.put(key, icon);
            } catch (Exception e) {
                log.error(e);
                return null;
            }
        }
        return icon;
    }

    @NotNull
    private static ImageDescriptor trackImages(
        @NotNull DBPImage icon, @NotNull ImageDescriptor source, @Nullable Map<String, String> fixedPalette
    ) {
        Map<String, String> palette = IconThemeManager.getPalette();
        class TrackedImageDescriptor extends ImageDescriptor implements IAdaptable {
            @Nullable
            @Override
            public <T> T getAdapter(@NotNull Class<T> adapter) {
                if (adapter == DBPImage.class) {
                    return adapter.cast(icon);
                }
                // Eclipse command renderers recover the icon URI from its image descriptor.
                // Only plain icons have a source URI; adapting composites would discard their overlays.
                if (icon instanceof DBIcon) {
                    URI uri = URI.create(icon.getLocation());
                    if (adapter == URI.class) {
                        return adapter.cast(uri);
                    }
                    if (adapter == URL.class) {
                        try {
                            return adapter.cast(uri.toURL());
                        } catch (MalformedURLException e) {
                            log.debug("Error adapting icon location", e);
                        }
                    }
                }
                return null;
            }

            @NotNull
            private ImageDescriptor currentSource() {
                // Composite descriptors cache their base pixels; rebuild them after a palette change.
                return fixedPalette != null || palette.equals(IconThemeManager.getPalette()) ? source : getImageDescriptor(icon);
            }

            @Nullable
            @Override
            public ImageData getImageData(int zoom) {
                return currentSource().getImageData(zoom);
            }

            @Nullable
            @Override
            public Image createImage(boolean returnMissingImageOnError, @Nullable Device device) {
                Image image = currentSource().createImage(returnMissingImageOnError, device);
                if (image != null) {
                    IconThemeManager.trackImage(image, icon);
                }
                return image;
            }
        }
        return new TrackedImageDescriptor();
    }

    static void disposeCachedImages() {
        for (Map<String, IconDescriptor> cache : List.of(imageMap, compositeMap)) {
            for (IconDescriptor descriptor : cache.values()) {
                if (descriptor.image != null && !descriptor.image.isDisposed()) {
                    descriptor.image.dispose();
                }
            }
            cache.clear();
        }
    }
}
