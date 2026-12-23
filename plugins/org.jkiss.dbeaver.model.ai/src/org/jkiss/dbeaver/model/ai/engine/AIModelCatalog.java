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
package org.jkiss.dbeaver.model.ai.engine;

import com.google.gson.Gson;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.Platform;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.meta.ForTest;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.utils.function.ThrowableFunction;
import org.osgi.framework.Bundle;
import org.osgi.framework.FrameworkUtil;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

public final class AIModelCatalog {
    private static final Log log = Log.getLog(AIModelCatalog.class);
    private static final String CATALOG_HOST = /*<LM-PROD-URL*/"dbeaver.com"/*/>*/;
    private static final URI CATALOG_URI = URI.create("https://" + CATALOG_HOST + "/info/ai_models_api.json");
    private static final Duration REFRESH_INTERVAL = Duration.ofDays(7);
    private static final Duration RETRY_INTERVAL = Duration.ofDays(1);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration POLL_INTERVAL = Duration.ofMillis(100);
    private static final Gson GSON = new Gson();
    private static final ThreadLocal<AIModelCatalog> testInstance = new ThreadLocal<>();

    @Nullable
    private final Path cacheFile;
    private final Clock clock;
    private final ThrowableFunction<DBRProgressMonitor, String, Exception> loader;
    private final Object refreshLock = new Object();
    private volatile CacheSnapshot snapshot = new CacheSnapshot(0, Map.of(), false);
    private volatile boolean initialized;
    private volatile boolean legacyProfileRefreshAttempted;

    @ForTest
    public AIModelCatalog(
        @Nullable Path cacheFile,
        @NotNull Clock clock,
        @NotNull ThrowableFunction<DBRProgressMonitor, String, Exception> loader
    ) {
        this.cacheFile = cacheFile;
        this.clock = clock;
        this.loader = loader;
    }

    @NotNull
    public static AIModelCatalog getInstance() {
        AIModelCatalog catalog = testInstance.get();
        return catalog == null ? InstanceHolder.INSTANCE : catalog;
    }

    @ForTest
    @NotNull
    public static AutoCloseable useForTests(@NotNull AIModelCatalog catalog) {
        AIModelCatalog previous = testInstance.get();
        testInstance.set(catalog);
        return () -> {
            if (previous == null) {
                testInstance.remove();
            } else {
                testInstance.set(previous);
            }
        };
    }

    @ForTest
    @NotNull
    public static AutoCloseable useForTests(@NotNull Map<String, Map<String, AIModelCatalogEntry>> models) {
        AIModelCatalog catalog = new AIModelCatalog(null, Clock.systemUTC(), monitor -> {
            throw new AssertionError("Unexpected catalog download in fixture");
        });
        Map<String, Provider> providers = new HashMap<>();
        models.forEach((id, entries) -> providers.put(id, new Provider(Map.copyOf(entries))));
        catalog.snapshot = new CacheSnapshot(Long.MAX_VALUE, Map.copyOf(providers), true);
        catalog.initialized = true;
        return useForTests(catalog);
    }

    @NotNull
    public Map<String, AIModelCatalogEntry> getModels(@NotNull String providerId) {
        return getModels(new VoidProgressMonitor(), providerId);
    }

    @NotNull
    public Map<String, AIModelCatalogEntry> getModels(@NotNull DBRProgressMonitor monitor, @NotNull String providerId) {
        checkCanceled(monitor);
        ensureCacheLoaded();
        refreshIfNeeded(monitor, false, false);
        return providerModels(snapshot, providerId);
    }

    @NotNull
    public List<AIModel> getProfileModels(
        @NotNull DBRProgressMonitor monitor,
        @NotNull String providerId,
        boolean forceRefresh
    ) throws DBException {
        checkCanceled(monitor);
        ensureCacheLoaded();
        Exception failure = refreshIfNeeded(monitor, forceRefresh, true);
        if (forceRefresh && failure != null) {
            throw new DBException("Unable to refresh the public AI model catalog", failure);
        }
        CacheSnapshot current = snapshot;
        if (!current.hasModelTypes()) {
            return List.of();
        }
        return providerModels(current, providerId).entrySet().stream()
            .filter(entry -> entry.getValue().isTextChatModel())
            .map(entry -> entry.getValue().enrich(new AIModel(entry.getKey(), null, Set.of(AIModelFeature.CHAT))))
            .toList();
    }

    @Nullable
    private Exception refreshIfNeeded(@NotNull DBRProgressMonitor monitor, boolean forceRefresh, boolean forProfile) {
        CacheSnapshot current = snapshot;
        // Readers of a current snapshot do not wait for a forced refresh to download or persist its replacement.
        if (!forceRefresh && clock.millis() < current.nextRefreshAt() && !needsLegacyRefresh(current, forProfile)) {
            return null;
        }
        synchronized (refreshLock) {
            checkCanceled(monitor);
            long now = clock.millis();
            current = snapshot;
            boolean refreshLegacy = needsLegacyRefresh(current, forProfile);
            if (!forceRefresh && now < current.nextRefreshAt() && !refreshLegacy) {
                return null;
            }
            Exception failure = refresh(monitor, now, forceRefresh, current);
            if (refreshLegacy && !(failure instanceof InterruptedException)) {
                legacyProfileRefreshAttempted = true;
            }
            return failure;
        }
    }

    private boolean needsLegacyRefresh(@NotNull CacheSnapshot current, boolean forProfile) {
        // Older snapshots can enrich native models but cannot safely populate the selector.
        return forProfile && !current.hasModelTypes() && !current.providers().isEmpty() && !legacyProfileRefreshAttempted;
    }

    @Nullable
    private Exception refresh(@NotNull DBRProgressMonitor monitor, long now, boolean forceRefresh, @NotNull CacheSnapshot current) {
        Exception failure = null;
        CacheSnapshot updated;
        try {
            Map<String, Provider> downloaded = readProviders(loader.apply(monitor));
            checkCanceled(monitor);
            updated = new CacheSnapshot(clock.millis() + REFRESH_INTERVAL.toMillis(), downloaded, true);
        } catch (OperationCanceledException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.debug("AI model catalog download interrupted", e);
            return e;
        } catch (Exception e) {
            checkCanceled(monitor);
            // A failed manual refresh must not invalidate a still-current snapshot.
            if (forceRefresh && now < current.nextRefreshAt()) {
                return e;
            }
            updated = new CacheSnapshot(now + RETRY_INTERVAL.toMillis(), current.providers(), current.hasModelTypes());
            log.debug("Unable to refresh AI model catalog; using cached metadata", e);
            failure = e;
        }
        checkCanceled(monitor);
        snapshot = updated;
        saveCache(updated);
        return failure;
    }

    @NotNull
    public Map<String, AIModelCatalogEntry> getCachedModels(@NotNull String providerId) {
        ensureCacheLoaded();
        return providerModels(snapshot, providerId);
    }

    private void ensureCacheLoaded() {
        if (!initialized) {
            synchronized (this) {
                loadCache();
            }
        }
    }

    @NotNull
    private static Map<String, AIModelCatalogEntry> providerModels(@NotNull CacheSnapshot current, @NotNull String providerId) {
        Provider provider = current.providers().get(providerId);
        return provider == null ? Map.of() : provider.models();
    }

    private void loadCache() {
        if (initialized) {
            return;
        }
        try {
            if (cacheFile == null || !Files.exists(cacheFile)) {
                return;
            }
            CacheSnapshot snapshot = GSON.fromJson(Files.readString(cacheFile), CacheSnapshot.class);
            if (snapshot == null || snapshot.providers() == null) {
                throw new IOException("Invalid AI model catalog cache");
            }
            this.snapshot = new CacheSnapshot(snapshot.nextRefreshAt(), immutableProviders(snapshot.providers()), snapshot.hasModelTypes());
        } catch (Exception e) {
            log.debug("Unable to read AI model catalog cache", e);
        } finally {
            initialized = true;
        }
    }

    private void saveCache(@NotNull CacheSnapshot updated) {
        if (cacheFile == null) {
            return;
        }
        try {
            Path directory = cacheFile.toAbsolutePath().getParent();
            Files.createDirectories(directory);
            Path temporaryFile = Files.createTempFile(directory, "ai-model-catalog-", ".tmp");
            try {
                Files.writeString(temporaryFile, GSON.toJson(updated));
                try {
                    Files.move(temporaryFile, cacheFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temporaryFile, cacheFile, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporaryFile);
            }
        } catch (Exception e) {
            log.debug("Unable to save AI model catalog cache; using in-memory metadata", e);
        }
    }

    @NotNull
    private static Map<String, Provider> readProviders(@NotNull String json) throws IOException {
        CatalogSnapshot snapshot = GSON.fromJson(json, CatalogSnapshot.class);
        Map<String, Provider> result = immutableProviders(snapshot == null ? null : snapshot.api());
        if (result.values().stream().allMatch(provider -> provider.models().isEmpty())) {
            throw new IOException("AI model catalog contains no models");
        }
        return result;
    }

    @NotNull
    private static Map<String, Provider> immutableProviders(@Nullable Map<String, Provider> parsed) throws IOException {
        if (parsed == null) {
            throw new IOException("Missing AI model catalog providers");
        }
        Map<String, Provider> result = new HashMap<>();
        for (var entry : parsed.entrySet()) {
            Provider provider = entry.getValue();
            if (provider == null || provider.models() == null) {
                throw new IOException("Missing model list for provider " + entry.getKey());
            }
            result.put(entry.getKey(), new Provider(Map.copyOf(provider.models())));
        }
        return Map.copyOf(result);
    }

    @NotNull
    private static String download(@NotNull DBRProgressMonitor monitor) throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newBuilder()
            .connectTimeout(REQUEST_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build()
        ) {
            return download(monitor, client);
        }
    }

    @NotNull
    static String download(@NotNull DBRProgressMonitor monitor, @NotNull HttpClient client) throws IOException, InterruptedException {
        checkCanceled(monitor);
        HttpRequest request = HttpRequest.newBuilder(CATALOG_URI)
            .timeout(REQUEST_TIMEOUT)
            .GET()
            .build();
        CompletableFuture<HttpResponse<byte[]>> future = client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
        try {
            while (!future.isDone()) {
                checkCanceled(monitor);
                Thread.sleep(POLL_INTERVAL);
            }
            checkCanceled(monitor);
            HttpResponse<byte[]> response = future.get();
            if (response.statusCode() != 200) {
                throw new IOException("AI model catalog returned HTTP " + response.statusCode());
            }
            return new String(response.body(), StandardCharsets.UTF_8);
        } catch (ExecutionException e) {
            throw new IOException("Unable to download AI model catalog", e.getCause());
        } finally {
            if (!future.isDone()) {
                future.cancel(true);
            }
        }
    }

    private static void checkCanceled(@NotNull DBRProgressMonitor monitor) {
        if (monitor.isCanceled()) {
            throw new OperationCanceledException();
        }
    }

    @NotNull
    private static AIModelCatalog createInstance() {
        Path cacheFile = null;
        try {
            Bundle bundle = FrameworkUtil.getBundle(AIModelCatalog.class);
            if (bundle != null) {
                cacheFile = Platform.getStateLocation(bundle).toPath().resolve("ai-model-catalog-" + CATALOG_HOST + ".json");
            }
        } catch (Exception e) {
            log.debug("Unable to locate AI model catalog cache directory", e);
        }
        return new AIModelCatalog(cacheFile, Clock.systemUTC(), AIModelCatalog::download);
    }

    private record Provider(@NotNull Map<String, AIModelCatalogEntry> models) {
    }

    private record CatalogSnapshot(@Nullable Map<String, Provider> api) {
    }

    private record CacheSnapshot(long nextRefreshAt, @NotNull Map<String, Provider> providers, boolean hasModelTypes) {
    }

    private static class InstanceHolder {
        private static final AIModelCatalog INSTANCE = createInstance();
    }
}
