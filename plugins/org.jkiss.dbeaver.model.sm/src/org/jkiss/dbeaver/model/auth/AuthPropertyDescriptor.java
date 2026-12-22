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
package org.jkiss.dbeaver.model.auth;

import org.eclipse.core.runtime.IConfigurationElement;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.impl.LocalizedPropertyDescriptor;
import org.jkiss.utils.CommonUtils;

/**
 * Auth provider property.
 * Has some extra attributes.
 */
public class AuthPropertyDescriptor extends LocalizedPropertyDescriptor {

    private final AuthPropertyEncryption encryption;
    private final transient AuthPropertyEncryption storageEncryption;
    private final boolean identifying; // Identifying parameter. Will be used during auth for user search by credentials
    private final boolean admin; // Parameter value can be configured in admin panel
    private final boolean user; // Parameter can be passed by end-user from UI

    public AuthPropertyDescriptor(@Nullable String category, @NotNull IConfigurationElement config) {
        super(category, config);

        this.encryption = CommonUtils.valueOf(AuthPropertyEncryption.class, config.getAttribute("encryption"), AuthPropertyEncryption.none);
        this.identifying = CommonUtils.getBoolean(config.getAttribute("identifying"), false);
        String storage = config.getAttribute("storageEncryption");
        this.storageEncryption = storage == null ? null : AuthPropertyEncryption.valueOf(storage);
        if (encryption == AuthPropertyEncryption.argon2id) {
            throw new IllegalArgumentException("Argon2id is only supported for credential storage");
        }
        if (storageEncryption != null && (storageEncryption != AuthPropertyEncryption.argon2id
            || identifying || encryption == AuthPropertyEncryption.none)) {
            throw new IllegalArgumentException("Storage encryption requires a non-identifying secret credential");
        }
        this.admin = CommonUtils.getBoolean(config.getAttribute("admin"), false);
        this.user = CommonUtils.getBoolean(config.getAttribute("user"), false);
    }

    public AuthPropertyEncryption getEncryption() {
        return encryption;
    }

    @Nullable
    public AuthPropertyEncryption getStorageEncryption() {
        return storageEncryption;
    }

    public boolean isIdentifying() {
        return identifying;
    }

    public boolean isAdmin() {
        return admin;
    }

    public boolean isUser() {
        return user;
    }
}
