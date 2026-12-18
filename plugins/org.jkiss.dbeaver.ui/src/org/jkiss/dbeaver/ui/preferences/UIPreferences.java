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
package org.jkiss.dbeaver.ui.preferences;

/**
 * AbstractPrefPage
 */
public abstract class UIPreferences {

    public static final String DRIVER_SELECTOR_SHOW_COMMERCIAL_DRIVERS = "driver.selector.showCommercialDrivers";

    // Kept to migrate the embedded auth checkbox to a browser profile.
    public static final String UI_USE_EMBEDDED_AUTH = "ui.use.redirect.auth"; //$NON-NLS-1$
    public static final String SWT_BROWSER_DEFAULT_TYPE_PROPERTY = "org.eclipse.swt.browser.DefaultType"; //$NON-NLS-1$

    public static final String FIND_REPLACE_HISTORY_SIZE = "ui.find.replace.history.size"; //$NON-NLS-1$

}
