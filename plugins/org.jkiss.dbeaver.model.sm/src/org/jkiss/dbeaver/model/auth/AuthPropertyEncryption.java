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

import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;
import org.jkiss.code.NotNull;
import org.jkiss.utils.SecurityUtils;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

/**
 * Auth provider property encryption
 */
public enum AuthPropertyEncryption {
    // Non-secure property
    none {
        @Override
        public String encrypt(String salt, String value) {
            return value;
        }
    },
    // Secure property, value passed to provided as-is
    plain {
        @Override
        public String encrypt(String salt, String value) {
            return value;
        }
    },
    // Secure property, value passed as MD5 hash
    hash {
        @Override
        public String encrypt(String salt, String value) {
            return SecurityUtils.makeDigest(salt, value);
        }
    },
    /** Takes a Base64-encoded random salt and returns Base64(salt || digest). */
    argon2id {
        @NotNull
        @Override
        public String encrypt(@NotNull String salt, @NotNull String value) {
            byte[] saltBytes = Base64.getDecoder().decode(salt);
            if (saltBytes.length != ARGON2_SALT_SIZE) {
                throw new IllegalArgumentException("Invalid Argon2id salt length");
            }
            var generator = new Argon2BytesGenerator();
            generator.init(new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withMemoryAsKB(19 * 1024)
                .withIterations(2)
                .withParallelism(1)
                .withSalt(saltBytes)
                .build());
            byte[] result = Arrays.copyOf(saltBytes, ARGON2_SALT_SIZE + ARGON2_HASH_SIZE);
            generator.generateBytes(value.getBytes(StandardCharsets.UTF_8), result, ARGON2_SALT_SIZE, ARGON2_HASH_SIZE);
            return Base64.getEncoder().encodeToString(result);
        }
    };

    public static final int ARGON2_SALT_SIZE = 16;
    public static final int ARGON2_HASH_SIZE = 32;

    public abstract String encrypt(String salt, String value);
}
