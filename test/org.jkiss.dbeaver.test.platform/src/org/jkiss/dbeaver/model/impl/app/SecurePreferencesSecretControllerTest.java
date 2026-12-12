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
package org.jkiss.dbeaver.model.impl.app;

import org.eclipse.equinox.security.storage.ISecurePreferences;
import org.eclipse.equinox.security.storage.SecurePreferencesFactory;
import org.jkiss.dbeaver.runtime.DBSecurityException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.security.ProviderException;

class SecurePreferencesSecretControllerTest {
    @Test
    void reportsMissingEncryptionPasswordAsSecurityError() throws Exception {
        String secretId = "test-secret";
        String message = "Linux keyring encryption password is missing";
        ProviderException missingPassword = new ProviderException(message);
        ISecurePreferences root = Mockito.mock(ISecurePreferences.class);
        ISecurePreferences node = Mockito.mock(ISecurePreferences.class);
        Mockito.when(root.node(SecurePreferencesSecretController.SECRET_PREFS_ROOT)).thenReturn(node);
        Mockito.when(node.get(secretId, null)).thenThrow(missingPassword);
        Mockito.doThrow(missingPassword).when(node).put(secretId, "replacement", true);

        try (var factory = Mockito.mockStatic(SecurePreferencesFactory.class, Mockito.withSettings().mockMaker("mock-maker-inline"))) {
            factory.when(SecurePreferencesFactory::getDefault).thenReturn(root);
            SecurePreferencesSecretController controller = SecurePreferencesSecretController.INSTANCE;

            DBSecurityException readError = Assertions.assertThrows(
                DBSecurityException.class, () -> controller.getPrivateSecretValue(secretId));
            DBSecurityException writeError = Assertions.assertThrows(
                DBSecurityException.class, () -> controller.setPrivateSecretValue(secretId, "replacement"));

            Assertions.assertSame(missingPassword, readError.getCause());
            Assertions.assertSame(missingPassword, writeError.getCause());
            Assertions.assertEquals(message, readError.getMessage());
        }
    }
}
