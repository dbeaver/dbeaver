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
package org.jkiss.dbeaver.ext.mysql.ui.views;

import org.eclipse.core.expressions.PropertyTester;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.mysql.model.MySQLUser;

/**
 * Lets menu expressions show only the lock command that applies to the selected accounts
 */
public class MySQLUserPropertyTester extends PropertyTester {

    public static final String NAMESPACE = "org.jkiss.dbeaver.ext.mysql.user"; //$NON-NLS-1$
    public static final String PROP_LOCKABLE = "lockable"; //$NON-NLS-1$
    public static final String PROP_UNLOCKABLE = "unlockable"; //$NON-NLS-1$

    @Override
    public boolean test(@NotNull Object receiver, @NotNull String property, @NotNull Object[] args, @Nullable Object expectedValue) {
        if (!(receiver instanceof MySQLUser user)) {
            return false;
        }
        return switch (property) {
            case PROP_LOCKABLE -> user.canChangeLockState(true);
            case PROP_UNLOCKABLE -> user.canChangeLockState(false);
            default -> false;
        };
    }
}
