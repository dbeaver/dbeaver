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

import org.eclipse.jface.preference.PreferenceConverter;
import org.eclipse.jface.preference.PreferenceStore;
import org.eclipse.swt.graphics.RGB;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Map;

class IconThemeTest {
    private static final RGB LIGHT_ACCENT = new RGB(51, 135, 197);
    private static final RGB DARK_ACCENT = new RGB(68, 137, 191);
    private static final RGB CUSTOM_ACCENT = new RGB(0, 1, 2);

    @Test
    void resetDefaultsFollowThemeChanges() {
        PreferenceStore store = new PreferenceStore();
        for (RGB accent : new RGB[] {LIGHT_ACCENT, DARK_ACCENT, LIGHT_ACCENT, DARK_ACCENT}) {
            IconThemeManager.updateColorDefaults(store, id -> BaseThemeSettings.ICON_ACCENT.equals(id) ? accent : null);
            Assertions.assertEquals(accent, PreferenceConverter.getDefaultColor(store, BaseThemeSettings.ICON_ACCENT));
            Assertions.assertTrue(store.isDefault(BaseThemeSettings.ICON_ACCENT));
        }
    }

    @Test
    void updatingDefaultsPreservesUserColor() {
        PreferenceStore store = new PreferenceStore();
        PreferenceConverter.setValue(store, BaseThemeSettings.ICON_ACCENT, CUSTOM_ACCENT);

        IconThemeManager.updateColorDefaults(store, id -> BaseThemeSettings.ICON_ACCENT.equals(id) ? DARK_ACCENT : null);

        Assertions.assertEquals(CUSTOM_ACCENT, PreferenceConverter.getColor(store, BaseThemeSettings.ICON_ACCENT));
        store.setToDefault(BaseThemeSettings.ICON_ACCENT);
        Assertions.assertEquals(DARK_ACCENT, PreferenceConverter.getColor(store, BaseThemeSettings.ICON_ACCENT));
    }

    @Test
    void updatingDefaultsDoesNotChangeSourcePaints() {
        PreferenceStore store = new PreferenceStore();
        String sourceId = BaseThemeSettings.ICON_ACCENT + ".source";
        PreferenceConverter.setDefault(store, sourceId, LIGHT_ACCENT);

        IconThemeManager.updateColorDefaults(store, id -> DARK_ACCENT);

        Assertions.assertEquals(LIGHT_ACCENT, PreferenceConverter.getDefaultColor(store, sourceId));
        Assertions.assertEquals(DARK_ACCENT, PreferenceConverter.getDefaultColor(store, BaseThemeSettings.ICON_BACKGROUND));
    }

    @Test
    void paletteUsesCurrentRegistryColors() {
        String sourceId = BaseThemeSettings.ICON_ACCENT + ".source";
        for (RGB accent : new RGB[] {LIGHT_ACCENT, DARK_ACCENT, CUSTOM_ACCENT, DARK_ACCENT, LIGHT_ACCENT}) {
            Map<String, RGB> colors = Map.of(sourceId, LIGHT_ACCENT, BaseThemeSettings.ICON_ACCENT, accent);
            Assertions.assertEquals(
                Map.of(SVGUtils.toHex(LIGHT_ACCENT), SVGUtils.toHex(accent)),
                IconThemeManager.readPalette(colors::get));
        }
    }
}
