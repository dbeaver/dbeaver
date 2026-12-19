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

import org.eclipse.jface.internal.provisional.resource.IImageURLModifier;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.FrameworkUtil;
import org.osgi.service.url.AbstractURLStreamHandlerService;
import org.osgi.service.url.URLConstants;
import org.osgi.service.url.URLStreamHandlerService;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Serves DBeaver SVG icons that Eclipse loads itself, such as command and part icons, in the current icon palette.
 */
@SuppressWarnings("restriction")
public final class ThemedIconURLModifier implements IImageURLModifier {
    private static final String PROTOCOL = "dbeaver-themed-icon";

    private final BundleContext context;

    /**
     * Serves the themed icons. Registered as a URL handler, because Eclipse copies the URL of an image
     * descriptor into icon URIs of the application model, which are parsed again later.
     */
    static final class Handler extends AbstractURLStreamHandlerService {
        @NotNull
        @Override
        public URLConnection openConnection(@NotNull URL url) {
            return new URLConnection(url) {
                @Override
                public void connect() {
                }

                @NotNull
                @Override
                public InputStream getInputStream() throws IOException {
                    String location = url.getPath().substring(1);
                    String svg;
                    try (var stream = URI.create(location).toURL().openStream()) {
                        svg = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                    }
                    return new ByteArrayInputStream(SVGUtils.themeSvg(location, svg).getBytes(StandardCharsets.UTF_8));
                }
            };
        }
    }

    /**
     * Returns the original location of an icon URL that this modifier rewrote.
     */
    @Nullable
    static String originalLocation(@Nullable String location) {
        String prefix = PROTOCOL + ":/";
        return location != null && location.startsWith(prefix) ? location.substring(prefix.length()) : location;
    }

    private ThemedIconURLModifier(@NotNull BundleContext context) {
        this.context = context;
    }

    public static void register(@NotNull BundleContext context) {
        context.registerService(
            URLStreamHandlerService.class,
            new Handler(),
            FrameworkUtil.asDictionary(Map.of(URLConstants.URL_HANDLER_PROTOCOL, new String[]{PROTOCOL})));
        context.registerService(IImageURLModifier.class, new ThemedIconURLModifier(context), null);
    }

    @Nullable
    @Override
    public URL modifyURL(@NotNull URL url) {
        String location = toPluginLocation(url);
        if (!SVGUtils.isThemeableSvg(location)) {
            return null;
        }
        try {
            return URI.create(PROTOCOL + ":/" + location).toURL();
        } catch (MalformedURLException | IllegalArgumentException e) {
            return null;
        }
    }

    @Nullable
    private String toPluginLocation(@NotNull URL url) {
        if (!"bundleentry".equals(url.getProtocol()) && !"bundleresource".equals(url.getProtocol())) {
            return url.toExternalForm();
        }
        // Bundle entry hosts are "<bundle id>.fwk<framework hash>".
        String host = url.getHost();
        int dot = host.indexOf('.');
        try {
            Bundle bundle = context.getBundle(Long.parseLong(dot < 0 ? host : host.substring(0, dot)));
            return bundle == null ? null : "platform:/plugin/" + bundle.getSymbolicName() + url.getPath();
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
