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
package org.jkiss.dbeaver.model.fs;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.spi.FileSystemProvider;

/**
 * Optional capability of an {@link OutputStream} that stages writes and publishes them only on successful close.
 * Flushing must not publish the staged data.
 */
public interface DBFAbortableOutputStream {
    /**
     * Discards unpublished data and releases resources without publishing. This is safe to call repeatedly, including
     * after a failed close. Even if cleanup fails, a subsequent close must not publish. If the stream has already
     * committed successfully, this method must leave the published data intact.
     *
     * @throws IOException if cleanup fails
     */
    void abort() throws IOException;

    /**
     * Optional marker for a {@link FileSystemProvider} whose plain output streams implement this contract.
     * Callers should open the actual stream directly instead of creating and deleting a file to probe writability.
     */
    interface Provider {
    }
}
