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
package org.jkiss.dbeaver.model.datadam.auth.desktop;

import org.jkiss.code.NotNull;

/** Receives notifications about changes to the desktop DataDam access state. */
public interface DBDamAccessListener {
    void accessChanging();

    void accessChanged(@NotNull DBDamTokenManager.Status status);

    /** Interactive sign-in completed and the token was saved. */
    default void signedIn() {
        accessChanged(DBDamTokenManager.Status.SIGNED_IN);
    }

    /** A credential was renewed for the same signed-in user; active connections can authenticate in place. */
    default void accessTokenRefreshed() {
    }
}
