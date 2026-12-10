/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2026 DBeaver Corp and others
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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Pattern;

final class Argon2idCredential {
    private static final Pattern CLIENT_DIGEST = Pattern.compile("[0-9a-f]{64}");
    private static final SecureRandom RANDOM = new SecureRandom();

    // Each hash uses 19 MiB of working memory and makes two passes over it in one lane.
    // These costs make each password guess more expensive without changing the output size.
    private static final int MEMORY_KIB = 19 * 1024;
    private static final int ITERATIONS = 2;
    private static final int PARALLELISM = 1;

    // A fresh random salt makes identical passwords produce different hashes.
    // HASH_BYTES is the fixed size of the result, not a measure of the hashing cost.
    private static final int SALT_BYTES = 16;
    private static final int HASH_BYTES = 32;

    // The stored verifier records the algorithm, version (19 = 0x13), and cost parameters
    // (m = memory in KiB, t = passes, p = lanes), followed by the salt and hash.
    private static final String PREFIX = "$argon2id$v=19$m=" + MEMORY_KIB + ",t=" + ITERATIONS + ",p=" + PARALLELISM + "$";

    private Argon2idCredential() {
    }

    @NotNull
    static String hash(@NotNull String value) {
        if (!CLIENT_DIGEST.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid password digest format");
        }
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        Base64.Encoder encoder = Base64.getEncoder().withoutPadding();
        return PREFIX + encoder.encodeToString(salt) + "$" + encoder.encodeToString(derive(value, salt));
    }

    static boolean matches(@NotNull String value, @NotNull String verifier) {
        // Only accept parameter profiles this implementation knows how to verify.
        if (!CLIENT_DIGEST.matcher(value).matches() || !verifier.startsWith(PREFIX)
            || verifier.length() != PREFIX.length() + 22 + 1 + 43 || verifier.charAt(PREFIX.length() + 22) != '$') {
            return false;
        }
        try {
            Base64.Decoder decoder = Base64.getDecoder();
            byte[] salt = decoder.decode(verifier.substring(PREFIX.length(), PREFIX.length() + 22));
            byte[] expected = decoder.decode(verifier.substring(PREFIX.length() + 23));
            return salt.length == SALT_BYTES && expected.length == HASH_BYTES
                && MessageDigest.isEqual(expected, derive(value, salt));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @NotNull
    private static byte[] derive(@NotNull String value, @NotNull byte[] salt) {
        Argon2BytesGenerator generator = new Argon2BytesGenerator();
        generator.init(new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withMemoryAsKB(MEMORY_KIB)
            .withIterations(ITERATIONS)
            .withParallelism(PARALLELISM)
            .withSalt(salt)
            .build());
        byte[] result = new byte[HASH_BYTES];
        generator.generateBytes(value.getBytes(StandardCharsets.US_ASCII), result);
        return result;
    }
}
