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

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PatchingExecutorTest {

    @Test
    void sharesWorkerLimitAndKeepsPoolAliveUntilLastExecutionFinishes() throws Exception {
        Set<Thread> workers = ConcurrentHashMap.newKeySet();
        CyclicBarrier barrier = new CyclicBarrier(2);
        Callable<Integer> task = () -> {
            workers.add(Thread.currentThread());
            barrier.await(1, TimeUnit.SECONDS);
            return 1;
        };
        try (PatchingExecutor first = PatchingExecutor.acquire(2);
             PatchingExecutor second = PatchingExecutor.acquire(2)) {
            List<Future<Integer>> tasks = new ArrayList<>();
            tasks.add(first.submit(task));
            tasks.add(second.submit(task));
            tasks.add(first.submit(task));
            tasks.add(second.submit(task));
            for (Future<Integer> future : tasks) {
                assertEquals(1, future.get(1, TimeUnit.SECONDS));
            }
            assertEquals(2, workers.size());

            first.close();
            assertThrows(IllegalStateException.class, () -> first.submit(() -> 1));
            assertEquals(7, second.submit(() -> 7).get(1, TimeUnit.SECONDS));
        }
    }

    @Test
    void releasesPoolWhenLastExecutionCloses() throws Exception {
        AtomicReference<Thread> firstWorker = new AtomicReference<>();
        try (PatchingExecutor first = PatchingExecutor.acquire(1)) {
            first.submit(() -> {
                firstWorker.set(Thread.currentThread());
                return 1;
            }).get(1, TimeUnit.SECONDS);
        }
        AtomicReference<Thread> nextWorker = new AtomicReference<>();
        try (PatchingExecutor next = PatchingExecutor.acquire(1)) {
            next.submit(() -> {
                nextWorker.set(Thread.currentThread());
                return 1;
            }).get(1, TimeUnit.SECONDS);
        }
        assertNotSame(firstWorker.get(), nextWorker.get());
    }

    @Test
    void rejectsNonPositiveParallelism() {
        assertThrows(IllegalArgumentException.class, () -> PatchingExecutor.acquire(0));
    }
}
