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
package org.jkiss.dbeaver.tools.babel;

import org.jkiss.code.NotNull;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Shares the configured worker limit across concurrent Maven patch executions.
 * Callers must await their submitted work before releasing their lease.
 */
final class PatchingExecutor implements AutoCloseable {

    private static final Map<Integer, SharedPool> POOLS = new HashMap<>();

    private final int parallelism;
    private final SharedPool pool;
    private boolean closed;

    private PatchingExecutor(int parallelism, @NotNull SharedPool pool) {
        this.parallelism = parallelism;
        this.pool = pool;
    }

    @NotNull
    static synchronized PatchingExecutor acquire(int parallelism) {
        if (parallelism < 1) {
            throw new IllegalArgumentException("Patching parallelism must be positive");
        }
        SharedPool pool = POOLS.computeIfAbsent(parallelism, SharedPool::new);
        pool.users++;
        return new PatchingExecutor(parallelism, pool);
    }

    @NotNull
    Future<Integer> submit(@NotNull Callable<Integer> task) {
        synchronized (PatchingExecutor.class) {
            if (closed) {
                throw new IllegalStateException("Patching executor has been released");
            }
            return pool.executor.submit(task);
        }
    }

    @Override
    public void close() {
        synchronized (PatchingExecutor.class) {
            if (closed) {
                return;
            }
            closed = true;
            if (--pool.users == 0) {
                POOLS.remove(parallelism);
                pool.executor.shutdown();
            }
        }
    }

    private static final class SharedPool {
        private final ExecutorService executor;
        private int users;

        private SharedPool(int parallelism) {
            executor = Executors.newFixedThreadPool(parallelism);
        }
    }
}
