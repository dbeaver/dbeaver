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
package org.jkiss.utils;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.app.DBPPlatform;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.ui.DBPPlatformUI;
import org.jkiss.dbeaver.utils.RuntimeUtils;
import org.jkiss.dbeaver.utils.RuntimeUtils.MacCandidate;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class RuntimeUtilsTest extends DBeaverUnitTest {

    @Test
    public void testRunTaskContinuesAfterEventDispatchException() {
        assertRunTaskContinuesAfterEventDispatchFailure(new IllegalStateException("UI callback failed"));
    }

    @Test
    public void testRunTaskContinuesAfterEventDispatchError() {
        assertRunTaskContinuesAfterEventDispatchFailure(new AssertionError("UI callback failed"));
    }

    private void assertRunTaskContinuesAfterEventDispatchFailure(@NotNull Throwable failure) {
        DBPPlatform platform = Mockito.mock(DBPPlatform.class, Mockito.RETURNS_DEEP_STUBS);
        DBPPlatformUI platformUI = Mockito.mock(DBPPlatformUI.class);
        CountDownLatch releaseTask = new CountDownLatch(1);
        AtomicInteger dispatchCount = new AtomicInteger();
        Mockito.when(platform.getApplication().isHeadlessMode()).thenReturn(false);
        Mockito.when(platformUI.readAndDispatchEvents()).thenAnswer(invocation -> {
            if (dispatchCount.incrementAndGet() == 1) {
                throw failure;
            }
            releaseTask.countDown();
            return false;
        });

        try (var workbench = Mockito.mockStatic(DBWorkbench.class, Mockito.withSettings().mockMaker("mock-maker-inline"))) {
            workbench.when(DBWorkbench::getPlatform).thenReturn(platform);
            workbench.when(DBWorkbench::getPlatformUI).thenReturn(platformUI);
            Assertions.assertTrue(RuntimeUtils.runTask(
                monitor -> releaseTask.await(2, TimeUnit.SECONDS),
                "Wait through UI callback failure",
                1000,
                true
            ));
            Assertions.assertTrue(dispatchCount.get() >= 2);
        } finally {
            releaseTask.countDown();
        }
    }

    @Test
    public void testHashMacAddressKeepsExistingFormat() throws NoSuchAlgorithmException {
        byte[] macAddress = {2, 1, 2, 3, 4, 5};
        Assertions.assertEquals("1UJA5Y1Q1JG8P", RuntimeUtils.hashMacAddress(macAddress));
    }

    @Test
    public void testSelectMacAddressIgnoresInterfaceOrder() {
        byte[] macAddress = {2, 1, 2, 3, 4, 5};
        var first = new MacCandidate("enp3s0", null, false, macAddress);
        var second = new MacCandidate("wlp2s0", null, false, new byte[] {2, 1, 2, 3, 4, 6});
        var bridge = new MacCandidate("br-4f3f05bcacc1", null, false, new byte[] {2, 1, 2, 3, 4, 7});
        var peers = new MacCandidate("awdl0", null, false, new byte[] {2, 1, 2, 3, 4, 8});
        var candidates = List.of(bridge, second, peers, first);

        Assertions.assertArrayEquals(macAddress, RuntimeUtils.selectMacAddress(candidates));
        Assertions.assertArrayEquals(macAddress, RuntimeUtils.selectMacAddress(candidates.reversed()));
    }

    @Test
    public void testMakePlatformResourceUrl() {
        Assertions.assertEquals(
            "platform:/plugin/org.jkiss.dbeaver.ui/icons/misc/search.svg",
            RuntimeUtils.makePlatformResourceUrl("org.jkiss.dbeaver.ui", "icons/misc/search.svg")
        );
    }

    @Test
    public void testSplitCommandLine() {
        Assertions.assertEquals(
            Arrays.asList("/bin/sh", "-c", "echo hello && echo world"),
            RuntimeUtils.splitCommandLine("/bin/sh -c 'echo hello && echo world'", true)
        );
    }

    @Test
    public void testBackslashPath() {
        Assertions.assertEquals(Collections.singletonList("C:\\Windows\\notepad.exe"), RuntimeUtils.splitCommandLine("C:\\Windows\\notepad.exe", false));
        Assertions.assertEquals(Collections.singletonList("C:\\Windows\\notepad.exe"), RuntimeUtils.splitCommandLine("C:\\\\Windows\\\\notepad.exe", true));
    }

    @Test
    public void testBackslashEscape() {
        Assertions.assertEquals(Arrays.asList("ls", "-l", "/home/folder with spaces"), RuntimeUtils.splitCommandLine("ls -l /home/folder\\ with\\ spaces", true));
        Assertions.assertEquals(Arrays.asList("ls", "-l", "/home/\"folder with quotes\""), RuntimeUtils.splitCommandLine("ls -l /home/\\\"folder\\ with\\ quotes\\\"", true));
    }

    @Test
    public void testWaitForFutureReturnsResult() throws ExecutionException, InterruptedException {
        CompletableFuture<String> future = CompletableFuture.completedFuture("result");

        Assertions.assertEquals(
            "result",
            RuntimeUtils.waitForFuture(future, new NullProgressMonitor(), 1, TimeUnit.SECONDS)
        );
    }

    @Test
    public void testWaitForFutureReturnsNullOnTimeout() throws ExecutionException, InterruptedException {
        // A never-completing future must not block the caller forever: the caller needs
        // the timeout to re-check whether the parser is still running.
        Assertions.assertNull(
            RuntimeUtils.waitForFuture(new CompletableFuture<>(), new NullProgressMonitor(), 10, TimeUnit.MILLISECONDS)
        );
    }

    @Test
    public void testWaitForFutureCancelsOnMonitor() {
        NullProgressMonitor monitor = new NullProgressMonitor();
        monitor.setCanceled(true);

        Assertions.assertThrows(
            CancellationException.class,
            () -> RuntimeUtils.waitForFuture(new CompletableFuture<>(), monitor, 1, TimeUnit.SECONDS)
        );
    }

    @Test
    public void testWaitForFutureCancelsDuringWait() throws InterruptedException {
        NullProgressMonitor monitor = new NullProgressMonitor();
        CompletableFuture<String> future = new CompletableFuture<>();
        Thread canceller = new Thread(() -> {
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            monitor.setCanceled(true);
        });
        canceller.start();
        long startNanos = System.nanoTime();
        Assertions.assertThrows(
            CancellationException.class,
            () -> RuntimeUtils.waitForFuture(future, monitor, 10, TimeUnit.SECONDS)
        );
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        canceller.join(2000);
        Assertions.assertTrue(
            elapsedMs < 3000,
            "waitForFuture should stop promptly after cancellation, took " + elapsedMs + " ms"
        );
    }

    @Test
    public void testWaitForFuturePropagatesFailure() {
        CompletableFuture<String> future = new CompletableFuture<>();
        future.completeExceptionally(new IllegalStateException("failure"));

        Assertions.assertThrows(
            ExecutionException.class,
            () -> RuntimeUtils.waitForFuture(future, new NullProgressMonitor(), 1, TimeUnit.SECONDS)
        );
    }

    @Test
    public void testSplitCommandLineStrictWithLiteralBackslashes() {
        Assertions.assertEquals(
            List.of("--user-data-dir=C:\\Browser Profiles\\", "--profile-directory=Default Profile", "", "", "/tmp/browser\\profile\\"),
            RuntimeUtils.splitCommandLine(
                "  --user-data-dir=\"C:\\Browser Profiles\\\"\t'--profile-directory=Default Profile' \"\" '' /tmp/browser\\profile\\",
                false,
                true
            )
        );
        Assertions.assertEquals(List.of(), RuntimeUtils.splitCommandLine(" \t ", false, true));
    }

    @Test
    public void testSplitCommandLineStrictWithEscapes() {
        Assertions.assertEquals(
            List.of("a b", "a\"b", "a'b", "a\\b", "a\\b"),
            RuntimeUtils.splitCommandLine("a\\ b \"a\\\"b\" 'a\\'b' \"a\\\\b\" 'a\\b'", true, true)
        );
    }

    @Test
    public void testSplitCommandLineStrictRejectsUnterminatedQuotes() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> RuntimeUtils.splitCommandLine("--arg='value", false, true));
        Assertions.assertThrows(IllegalArgumentException.class, () -> RuntimeUtils.splitCommandLine("--arg=\"value", false, true));
    }

    @Test
    public void testSplitCommandLineStrictRejectsNul() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> RuntimeUtils.splitCommandLine("'a\0b'", false, true));
        Assertions.assertThrows(IllegalArgumentException.class, () -> RuntimeUtils.splitCommandLine("a\\\0b", true, true));
        Assertions.assertThrows(IllegalArgumentException.class, () -> RuntimeUtils.splitCommandLine("\"a\\\0b\"", true, true));
    }

    @Test
    public void testSplitCommandLineStrictRejectsDanglingEscapes() {
        Assertions.assertThrows(IllegalArgumentException.class, () -> RuntimeUtils.splitCommandLine("value\\", true, true));
        Assertions.assertThrows(IllegalArgumentException.class, () -> RuntimeUtils.splitCommandLine("\"value\\", true, true));
    }

    @Test
    public void testSplitCommandLineLenientAcceptsMalformedInput() {
        Assertions.assertEquals(List.of("a\0b"), RuntimeUtils.splitCommandLine("a\0b", false));
        Assertions.assertEquals(List.of("value"), RuntimeUtils.splitCommandLine("'value", false));
        Assertions.assertEquals(List.of("value\\"), RuntimeUtils.splitCommandLine("value\\", true));
        Assertions.assertEquals(List.of("value\\"), RuntimeUtils.splitCommandLine("'value\\", true));
        Assertions.assertEquals(List.of("value\\"), RuntimeUtils.splitCommandLine("\"value\\", true));
    }
}
