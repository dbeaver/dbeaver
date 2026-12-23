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
package org.jkiss.dbeaver.jdbc.guard;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeTransform;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.nio.file.CopyOption;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.security.ProtectionDomain;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

public final class JdbcAgent {
    private static final ClassDesc GUARD = ClassDesc.of(WriteGuard.class.getName());

    public static void premain(@Nullable String args, @NotNull Instrumentation instrumentation) throws Exception {
        if (args != null && !args.isBlank()) {
            throw new IllegalArgumentException("jdbc-guard.jar takes no arguments");
        }
        if (WriteGuard.class.getClassLoader() != null || !instrumentation.isRetransformClassesSupported()) {
            throw new IllegalStateException("jdbc-guard.jar must be on the bootstrap path with retransformation enabled");
        }
        WriteGuard.initialize();
        var provider = FileSystems.getDefault().provider().getClass();
        // Instance methods: slot 0 is the receiver, slots 1 and 2 are the first two arguments.
        Map<Method, Consumer<CodeBuilder>> hooks = new HashMap<>();
        // JDK 25 passes a null directory for the default temporary location.
        Class<?> helper = Class.forName("java.nio.file.TempFileHelper");
        hooks.put(helper.getDeclaredMethod(
            "createTempFile", Path.class, String.class, String.class, FileAttribute[].class),
            b -> redirectTempDirectory(b, Path.class, 0));
        hooks.put(helper.getDeclaredMethod("createTempDirectory", Path.class, String.class, FileAttribute[].class),
            b -> redirectTempDirectory(b, Path.class, 0));
        hooks.put(File.class.getMethod("createTempFile", String.class, String.class, File.class),
            b -> redirectTempDirectory(b, File.class, 2));
        hooks.put(FileOutputStream.class.getDeclaredMethod("open", String.class, boolean.class),
            b -> check(b.aload(1), String.class));
        hooks.put(RandomAccessFile.class.getDeclaredMethod("open", String.class, int.class),
            b -> check(b.aload(1).iload(2), String.class, int.class));
        for (String name : Set.of("createNewFile", "delete", "deleteOnExit", "mkdir", "mkdirs")) {
            hooks.put(File.class.getMethod(name), b -> check(b.aload(0), File.class));
        }
        hooks.put(File.class.getMethod("renameTo", File.class), b -> {
            check(b.aload(0), File.class);
            check(b.aload(1), File.class);
        });
        Consumer<CodeBuilder> channel = b -> check(b.aload(1).aload(2), Path.class, Set.class);
        hooks.put(provider.getMethod("newByteChannel", Path.class, Set.class, FileAttribute[].class), channel);
        hooks.put(provider.getMethod("newFileChannel", Path.class, Set.class, FileAttribute[].class), channel);
        hooks.put(provider.getMethod("newAsynchronousFileChannel",
            Path.class, Set.class, ExecutorService.class, FileAttribute[].class), channel);
        for (String name : Set.of("delete", "deleteIfExists")) {
            hooks.put(provider.getMethod(name, Path.class), b -> check(b.aload(1), Path.class));
        }
        hooks.put(provider.getMethod("copy", Path.class, Path.class, CopyOption[].class), b -> check(b.aload(2), Path.class));
        hooks.put(provider.getMethod("move", Path.class, Path.class, CopyOption[].class), b -> {
            check(b.aload(1), Path.class);
            check(b.aload(2), Path.class);
        });
        hooks.put(provider.getMethod("createDirectory", Path.class, FileAttribute[].class), b -> check(b.aload(1), Path.class));
        hooks.put(provider.getMethod("createLink", Path.class, Path.class), b -> check(b));
        hooks.put(provider.getMethod("createSymbolicLink", Path.class, Path.class, FileAttribute[].class), b -> check(b));
        var transformer = new OpenTransformer(hooks);
        instrumentation.addTransformer(transformer, true);
        instrumentation.retransformClasses(hooks.keySet().stream().map(Method::getDeclaringClass).distinct().toArray(Class<?>[]::new));
        // Instrumentation otherwise silently ignores exceptions thrown by transformers.
        if (transformer.installed.size() != hooks.size()) {
            throw new IllegalStateException("Incomplete JDBC write guard: " + transformer.installed);
        }
    }

    private static void redirectTempDirectory(@NotNull CodeBuilder builder, @NotNull Class<?> type, int slot) {
        var signature = MethodType.methodType(type, type);
        builder.aload(slot).invokestatic(GUARD, "tempDirectory", MethodTypeDesc.ofDescriptor(signature.descriptorString())).astore(slot);
    }

    private static void check(@NotNull CodeBuilder builder, @NotNull Class<?>... parameters) {
        var signature = MethodType.methodType(void.class, parameters);
        builder.invokestatic(GUARD, "check", MethodTypeDesc.ofDescriptor(signature.descriptorString()));
    }

    private static final class OpenTransformer implements ClassFileTransformer {
        private final Map<Method, Consumer<CodeBuilder>> hooks;
        private final Set<Method> installed = ConcurrentHashMap.newKeySet();

        OpenTransformer(@NotNull Map<Method, Consumer<CodeBuilder>> hooks) {
            this.hooks = hooks;
        }

        @Override
        @Nullable
        public byte[] transform(
            @Nullable ClassLoader loader,
            @Nullable String name,
            @Nullable Class<?> type,
            @Nullable ProtectionDomain domain,
            @NotNull byte[] bytes
        ) {
            if (type == null) {
                return null;
            }
            var cf = ClassFile.of();
            byte[] result = null;
            for (Method hook : hooks.keySet()) {
                if (hook.getDeclaringClass() != type) {
                    continue;
                }
                var signature = MethodType.methodType(hook.getReturnType(), hook.getParameterTypes());
                var model = cf.parse(result == null ? bytes : result);
                result = cf.transformClass(model, ClassTransform.transformingMethodBodies(
                    method -> method.methodName().equalsString(hook.getName())
                        && method.methodType().equalsString(signature.descriptorString()),
                    new CodeTransform() {
                        @Override
                        public void atStart(@NotNull CodeBuilder builder) {
                            hooks.get(hook).accept(builder);
                            installed.add(hook);
                        }

                        @Override
                        public void accept(@NotNull CodeBuilder builder, @NotNull CodeElement element) {
                            builder.with(element);
                        }
                    }
                ));
            }
            return result;
        }
    }
}
