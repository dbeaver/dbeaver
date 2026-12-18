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
package org.jkiss.dbeaver.utils;

import org.eclipse.core.internal.runtime.Activator;
import org.eclipse.core.internal.runtime.CommonMessages;
import org.eclipse.core.internal.runtime.InternalPlatform;
import org.eclipse.core.runtime.*;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.core.runtime.jobs.JobGroup;
import org.eclipse.osgi.service.localization.BundleLocalization;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBConstants;
import org.jkiss.dbeaver.model.connection.DBPNativeClientLocation;
import org.jkiss.dbeaver.model.meta.ComponentReference;
import org.jkiss.dbeaver.model.runtime.*;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.BeanUtils;
import org.jkiss.utils.CommonUtils;
import org.jkiss.utils.StandardConstants;
import org.osgi.framework.*;

import java.io.*;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.*;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.SimpleDateFormat;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

/**
 * RuntimeUtils
 */
public final class RuntimeUtils {

    public static final String ENV_WORKSPACE_PATH = "DBEAVER_WORKSPACE";
    public static final String ENV_DATA_PATH = "DBEAVER_DATA";
    public static final String NO_MAC_HASH = "NOMACADDR";
    public static final String MAC_HASH_ERROR = "XXXXXXXXXX";

    private static final Log log = Log.getLog(RuntimeUtils.class);

    private static final boolean IS_OS_ARCH_AARCH64;
    private static final boolean IS_OS_ARCH_AMD64;
    private static final boolean IS_LINUX;
    private static final boolean IS_MACOS;
    private static final boolean IS_WINDOWS;

    private static final byte[] NULL_MAC_ADDRESS = new byte[] {0, 0, 0, 0, 0, 0};
    private static final byte[] PLACEHOLDER_MAC_ADDRESS = {2, 0, 0, 0, 0, 0};
    private static final Pattern PEER_INTERFACE = Pattern.compile("(?:awdl|llw)\\d+");
    private static final Pattern VIRTUAL_INTERFACE = Pattern.compile(
        "(?:bridge|docker|virbr|vboxnet|vmnet|vmenet|tun|tap|utun)\\d+|veth\\w+|br-[0-9a-f]{12}"
    );
    private static final Pattern WINDOWS_VIRTUAL_INTERFACE = Pattern.compile(
        "\\b(?:virtual|vmware|hyper-v|vethernet|virtualbox)\\b", Pattern.CASE_INSENSITIVE
    );

    static {
        String arch = Platform.getOSArch();
        IS_OS_ARCH_AARCH64 = Platform.ARCH_AARCH64.equals(arch);
        IS_OS_ARCH_AMD64 = Platform.ARCH_X86_64.equals(arch);

        String os = Platform.getOS();
        IS_LINUX = Platform.OS_LINUX.equals(os);
        IS_MACOS = Platform.OS_MACOSX.equals(os);
        IS_WINDOWS = Platform.OS_WIN32.equals(os);
    }

    private RuntimeUtils() {
        //intentionally left blank
    }

    @Nullable
    public static <T> T getObjectAdapter(@NotNull Object adapter, @NotNull Class<T> objectType) {
        return Platform.getAdapterManager().getAdapter(adapter, objectType);
    }

    @Nullable
    public static <T> T getObjectAdapter(@NotNull Object adapter, @NotNull Class<T> objectType, boolean force) {
        IAdapterManager adapterManager = Platform.getAdapterManager();
        if (force) {
            adapterManager.loadAdapter(adapter, objectType.getName());
        }
        return adapterManager.getAdapter(adapter, objectType);
    }

    @NotNull
    public static DBRProgressMonitor makeMonitor(@NotNull IProgressMonitor monitor) {
        if (monitor instanceof DBRProgressMonitor monitor1) {
            return monitor1;
        }
        return new DefaultProgressMonitor(monitor);
    }

    @NotNull
    public static IProgressMonitor getNestedMonitor(@NotNull DBRProgressMonitor monitor) {
        if (monitor instanceof IProgressMonitor monitor1) {
            return monitor1;
        }
        return monitor.getNestedMonitor();
    }

    @NotNull
    public static File getUserHomeDir() {
        String userHome = System.getProperty(StandardConstants.ENV_USER_HOME); //$NON-NLS-1$
        if (userHome == null) {
            userHome = ".";
        }
        return new File(userHome);
    }

    @NotNull
    public static Path getUserHomePath() {
        String userHome = System.getProperty(StandardConstants.ENV_USER_HOME); //$NON-NLS-1$
        if (userHome == null) {
            userHome = ".";
        }
        return Path.of(userHome);
    }

    @NotNull
    public static String getCurrentDate() {
        return new SimpleDateFormat(GeneralUtils.DEFAULT_DATE_PATTERN, Locale.ENGLISH).format(new Date()); //$NON-NLS-1$
    }

    @NotNull
    public static String getCurrentTime() {
        return new SimpleDateFormat(GeneralUtils.DEFAULT_TIME_PATTERN, Locale.ENGLISH).format(new Date()); //$NON-NLS-1$
    }

    @NotNull
    public static String getCurrentTimeStamp() {
        return new SimpleDateFormat(GeneralUtils.DEFAULT_TIMESTAMP_PATTERN, Locale.ENGLISH).format(new Date()); //$NON-NLS-1$
    }

    public static boolean isTypeSupported(Class<?> type, Class<?>[] supportedTypes) {
        if (type == null || ArrayUtils.isEmpty(supportedTypes)) {
            return false;
        }
        for (Class<?> tmp : supportedTypes) {
            if (tmp.isAssignableFrom(type)) {
                return true;
            }
        }
        return false;
    }

    @NotNull
    public static String getNativeBinaryName(String binName) {
        return isWindows() ? binName + ".exe" : binName;
    }

    @NotNull
    public static File getNativeClientBinary(@NotNull DBPNativeClientLocation home, @Nullable String binFolder, @NotNull String binName) throws IOException {
        binName = getNativeBinaryName(binName);
        File dumpBinary = new File(home.getPath(),
            binFolder == null ? binName : binFolder + "/" + binName);
        if (!dumpBinary.exists()) {
            dumpBinary = new File(home.getPath(), binName);
            if (!dumpBinary.exists()) {
                throw new IOException("Utility '" + binName + "' not found in client home '" + home.getDisplayName() + "' (" + home.getPath().getAbsolutePath() + ")");
            }
        }
        return dumpBinary;
    }

    @NotNull
    public static IStatus stripStack(@NotNull IStatus status) {
        if (status instanceof MultiStatus) {
            IStatus[] children = status.getChildren();
            for (int i = 0; i < children.length; i++) {
                children[i] = stripStack(children[i]);
            }
            return new MultiStatus(status.getPlugin(), status.getCode(), children, status.getMessage(), null);
        } else if (status instanceof Status) {
            String messagePrefix;
            if (status.getException() != null && (CommonUtils.isEmpty(status.getException().getMessage()))) {
                messagePrefix = status.getException().getClass().getName() + ": ";
                return new Status(status.getSeverity(), status.getPlugin(), status.getCode(), messagePrefix + status.getMessage(), null);
            } else {
                return status;
            }
        }
        return status;
    }

    public static void pause(int ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            log.debug("Sleep interrupted", e);
        }
    }

    /**
     * Consider using {@link DurationFormatter#format(Duration, DurationFormat)} instead
     */
    @NotNull
    public static String formatExecutionTime(long ms) {
        return DurationFormatter.format(Duration.ofMillis(ms), DurationFormat.MEDIUM);
    }

    /**
     * Returns a platform URL for a path relative to the root of a plug-in bundle.
     */
    @NotNull
    public static String makePlatformResourceUrl(@NotNull String pluginId, @NotNull String resourcePath) {
        return "platform:/plugin/" + pluginId + "/" + resourcePath;
    }

    @NotNull
    public static Path getPlatformFile(@NotNull String platformURL) throws IOException {
        URL url = new URL(platformURL);
        URL fileURL = FileLocator.toFileURL(url);
        return getLocalFileFromURL(fileURL);
    }

    @NotNull
    public static Path getLocalFileFromURL(@NotNull URL fileURL) throws IOException {
        // Escape spaces to avoid URI syntax error
        try {
            URI filePath = GeneralUtils.makeURIFromFilePath(fileURL.toString());
            /*
                File can't accept URI with file authority in it. This created a problem for shared folders.
                see dbeaver#15117
             */
            if (filePath.getAuthority() != null) {
                return Path.of(filePath.getSchemeSpecificPart());
            }
            return Path.of(filePath);
        } catch (URISyntaxException e) {
            throw new IOException("Bad local file path: " + fileURL, e);
        }
    }

    @NotNull
    public static Path getLocalPathFromURL(@NotNull URL fileURL) throws IOException {
        // Escape spaces to avoid URI syntax error
        try {
            URI filePath = GeneralUtils.makeURIFromFilePath(fileURL.toString());
            /*
                File can't accept URI with file authority in it. This created a problem for shared folders.
                see dbeaver#15117
             */
            if (filePath.getAuthority() != null) {
                return Path.of(filePath.getSchemeSpecificPart());
            }
            return Path.of(filePath);
        } catch (URISyntaxException e) {
            throw new IOException("Bad local file path: " + fileURL, e);
        }
    }

    /**
     * Waits for the future to complete while checking the monitor for cancellation.
     *
     * @return the future result, or {@code null} if the wait timed out
     */
    @Nullable
    public static <T> T waitForFuture(
        @NotNull Future<T> future,
        @NotNull IProgressMonitor monitor,
        long timeout,
        @NotNull TimeUnit timeUnit
    ) throws ExecutionException, InterruptedException {
        long timeoutNanos = timeUnit.toNanos(Math.max(0L, timeout));
        long pollNanos = TimeUnit.MILLISECONDS.toNanos(100);
        long startNanos = System.nanoTime();
        while (true) {
            if (monitor.isCanceled()) {
                throw new CancellationException();
            }
            long elapsed = System.nanoTime() - startNanos;
            long remaining = Math.max(0L, timeoutNanos - elapsed);
            try {
                T result = future.get(Math.min(remaining, pollNanos), TimeUnit.NANOSECONDS);
                if (monitor.isCanceled()) {
                    throw new CancellationException();
                }
                return result;
            } catch (TimeoutException e) {
                if (System.nanoTime() - startNanos >= timeoutNanos) {
                    return null;
                }
            }
        }
    }

    public static boolean runTask(@NotNull DBRRunnableWithProgress task, @NotNull String taskName, final long waitTime) {
        return runTask(task, taskName, waitTime, false);
    }

    public static boolean runTask(
        @NotNull DBRRunnableWithProgress task,
        @NotNull String taskName,
        final long waitTime,
        boolean hidden
    ) {
        final MonitoringTask monitoringTask = new MonitoringTask(task);
        Job monitorJob = new AbstractJob(taskName) {
            {
                setSystem(hidden);
                setUser(!hidden);
            }

            @NotNull
            @Override
            protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                monitor.beginTask(getName(), 1);
                try {
                    monitor.subTask("Execute task");
                    monitoringTask.run(monitor);
                } catch (InvocationTargetException e) {
                    log.error(getName() + " - error", e.getTargetException());
                    return Status.OK_STATUS;
                } catch (InterruptedException e) {
                    // do nothing
                } finally {
                    monitor.done();
                }
                return Status.OK_STATUS;
            }
        };

        monitorJob.schedule();

        // Short pause. Eclipse 2023-12 seems to have an issue which locks readAndDispatchEvents
        pause(10);
        // Wait for job to finish
        boolean headlessMode = DBWorkbench.getPlatform().getApplication().isHeadlessMode();
        long startTime = System.currentTimeMillis();
        while (!monitoringTask.finished) {
            if (waitTime > 0 && System.currentTimeMillis() - startTime > waitTime) {
                break;
            }
            try {
                if (headlessMode || !DBWorkbench.getPlatformUI().readAndDispatchEvents()) {
                    pause(50);
                }
            } catch (Throwable e) {
                // Dispatched UI callbacks are unrelated to the task we are waiting for.
                log.error("Error dispatching UI events while waiting for task '" + taskName + "'", e);
            }
        }

        return monitoringTask.finished;
    }

    public static void scheduleJob(@NotNull String task, @NotNull DBRRunnableWithProgress rwp) {
        new AbstractJob(task) {
            @NotNull
            @Override
            protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                try {
                    rwp.run(monitor);
                } catch (InvocationTargetException e) {
                    return GeneralUtils.makeExceptionStatus(e);
                } catch (InterruptedException e) {
                    return Status.CANCEL_STATUS;
                }
                return Status.OK_STATUS;
            }
        }.schedule();
    }

    @NotNull
    public static String executeProcess(@NotNull String binPath, @Nullable String... args) throws DBException {
        try {
            String[] cmdBin = {binPath};
            String[] cmd = args == null ? cmdBin : ArrayUtils.concatArrays(cmdBin, args);
            Process p = Runtime.getRuntime().exec(cmd);
            try {
                StringBuilder out = new StringBuilder();
                readStringToBuffer(p.getInputStream(), out);

                if (out.isEmpty()) {
                    StringBuilder err = new StringBuilder();
                    readStringToBuffer(p.getErrorStream(), err);
                    return err.toString();
                }

                return out.toString();
            } finally {
                p.destroy();
            }
        } catch (Exception ex) {
            throw new DBException("Error executing process " + binPath, ex);
        }
    }

    @NotNull
    public static String executeProcessAndCheckResult(
        @NotNull String binPath,
        @Nullable String... args
    ) throws DBException {
        try {
            String[] cmdBin = {binPath};
            String[] cmd = args == null ? cmdBin : ArrayUtils.concatArrays(cmdBin, args);
            Process p = Runtime.getRuntime().exec(cmd);
            return getProcessResults(p);
        } catch (Exception ex) {
            if (ex instanceof DBException dbe) {
                throw dbe;
            }
            throw new DBException("Error executing process " + binPath, ex);
        }
    }

    @NotNull
    public static String getProcessResults(@NotNull Process p) throws IOException, InterruptedException, DBException {
        try {
            StringBuilder out = new StringBuilder();
            readStringToBuffer(p.getInputStream(), out);

            StringBuilder err = new StringBuilder();
            readStringToBuffer(p.getErrorStream(), err);

            p.waitFor();
            if (p.exitValue() != 0) {
                throw new DBException(err.toString());
            }

            return out.toString();
        } finally {
            p.destroy();
        }
    }

    private static void readStringToBuffer(@NotNull InputStream is, @NotNull StringBuilder out) throws IOException {
        try (BufferedReader input = new BufferedReader(new InputStreamReader(is))) {
            for (; ; ) {
                String line = input.readLine();
                if (line == null) {
                    break;
                }
                if (!out.isEmpty()) {
                    out.append("\n");
                }
                out.append(line);
            }
        }
    }

    public static boolean isWindows() {
        return IS_WINDOWS;
    }


    /**
     * Checks if current application is shipped from Windows store
     *
     * @return true if shipped from Windows store, false if not.
     */
    public static boolean isWindowsStoreApplication() {
        if (!IS_WINDOWS) {
            return false;
        }
        final String property = System.getProperty(DBConstants.IS_WINDOWS_STORE_APP);
        return property != null && property.equalsIgnoreCase("true");
    }

    public static boolean isMacOS() {
        return IS_MACOS;
    }

    public static boolean isLinux() {
        return IS_LINUX;
    }

    /**
     * Checks if the system is running Linux with the Wayland server.
     *
     * @return true if running on Wayland, false otherwise
     */
    public static boolean isWayland() {
        return isLinux() && CommonUtils.isNotEmpty(System.getenv("WAYLAND_DISPLAY"));
    }

    /**
     * Determines whether the <i>OS</i> ISA is AArch64.
     *
     * <p>Note that this method is designed to tell the <i>OS</i> ISA, not <i>JVM</i> ISA.
     *
     * @return {@code true} if the OS ISA is AArch64
     */
    public static boolean isOSArchAArch64() {
        return IS_OS_ARCH_AARCH64;
    }

    /**
     * Determines whether the <i>OS</i> ISA is AMD64.
     *
     * <p>Note that this method is designed to tell the <i>OS</i> ISA, not <i>JVM</i> ISA.
     *
     * @return {@code true} if the OS ISA is AMD64
     */
    public static boolean isOSArchAMD64() {
        return IS_OS_ARCH_AMD64;
    }

    /**
     * Retrieves version of the operating system.
     *
     * @return version of the operating system, or {@link Version#emptyVersion} if the version is unknown
     * @see #isOSVersionAtLeast(int, int, int)
     */
    @NotNull
    public static Version getOSVersion() {
        String version = System.getProperty("os.version");
        if (version != null) {
            try {
                return new Version(version);
            } catch (IllegalArgumentException e) {
                log.debug("Error parsing OS version: " + version, e);
            }
        }
        return Version.emptyVersion;
    }

    public static boolean isOSVersionAtLeast(int major, int minor, int micro) {
        Version expected = new Version(major, minor, micro);
        Version actual = getOSVersion();
        return actual.compareTo(expected) >= 0;
    }

    public static void setThreadName(@NotNull String name) {
        Thread.currentThread().setName("DBeaver: " + name);
    }

    @NotNull
    public static byte[] getLocalMacAddress() throws IOException {
        InetAddress localHost = getLocalHostOrLoopback();
        NetworkInterface ni = NetworkInterface.getByInetAddress(localHost);
        if (ni == null) {
            Enumeration<NetworkInterface> niEnum = NetworkInterface.getNetworkInterfaces();
            if (niEnum.hasMoreElements()) {
                ni = niEnum.nextElement();
            }
        }
        return ni == null || ni.getHardwareAddress() == null ? NULL_MAC_ADDRESS : ni.getHardwareAddress();
    }

    @NotNull
    public static String hashMacAddress(@NotNull byte[] macAddress) throws NoSuchAlgorithmException {
        byte[] digest = MessageDigest.getInstance("MD5").digest(macAddress);
        long value = 0;
        for (int i = 0; i < digest.length; i++) {
            value += (long) digest[i] << (i * Byte.SIZE);
        }
        return Long.toString(Math.abs(value), Character.MAX_RADIX).toUpperCase();
    }

    @Nullable
    public static byte[] selectMacAddress() throws SocketException {
        List<MacCandidate> candidates = new ArrayList<>();
        for (NetworkInterface networkInterface : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            try {
                byte[] address = networkInterface.getHardwareAddress();
                if (address == null) {
                    continue;
                }
                String displayName = IS_WINDOWS ? networkInterface.getDisplayName() : null;
                boolean fallback = networkInterface.isVirtual() || networkInterface.isPointToPoint() || networkInterface.isLoopback();
                candidates.add(new MacCandidate(networkInterface.getName(), displayName, fallback, address));
            } catch (SocketException e) {
                log.debug("Cannot read network interface " + networkInterface.getName(), e);
            }
        }
        return selectMacAddress(candidates);
    }

    @Nullable
    public static byte[] selectMacAddress(@NotNull List<MacCandidate> candidates) {
        return candidates.stream()
            .filter(candidate -> isUsableMacAddress(candidate.address()))
            .min(Comparator.comparingInt(RuntimeUtils::macInterfacePriority).thenComparing(MacCandidate::name))
            .map(MacCandidate::address)
            .orElse(null);
    }

    private static boolean isUsableMacAddress(@NotNull byte[] address) {
        boolean allZero = true;
        boolean allOnes = true;
        for (byte octet : address) {
            allZero &= octet == 0;
            allOnes &= octet == (byte) 0xff;
        }
        return !allZero && !allOnes && !Arrays.equals(address, PLACEHOLDER_MAC_ADDRESS);
    }

    private static int macInterfacePriority(@NotNull MacCandidate candidate) {
        if (PEER_INTERFACE.matcher(candidate.name()).matches()) {
            return 2;
        }
        String displayName = candidate.windowsDisplayName();
        boolean windowsVirtual = displayName != null && WINDOWS_VIRTUAL_INTERFACE.matcher(displayName).find();
        return candidate.fallback() || VIRTUAL_INTERFACE.matcher(candidate.name()).matches() || windowsVirtual ? 1 : 0;
    }

    public record MacCandidate(
        @NotNull String name,
        @Nullable String windowsDisplayName,
        boolean fallback,
        @NotNull byte[] address
    ) {
    }

    @NotNull
    public static InetAddress getLocalHostOrLoopback() {
        try {
            return InetAddress.getLocalHost();
        } catch (UnknownHostException e) {
            // dbeaver/pro#2157
            log.debug("Error resolving localhost address: " + e.getMessage());
            return InetAddress.getLoopbackAddress();
        }
    }

    /**
     * Splits command line string into a list of separate arguments,
     * respecting quoted strings and escaped characters, similar to
     * how terminals do that.
     *
     * @param input            input string to be split
     * @param escapesSupported whether escapes using {@code \} are supported or not
     * @return a list of separate, unquoted arguments
     */
    @NotNull
    public static List<String> splitCommandLine(@NotNull String input, boolean escapesSupported) {
        return splitCommandLine(input, escapesSupported, false);
    }

    /**
     * Splits a command line into separate arguments, respecting quoted strings and optional backslash escapes.
     *
     * @param input            input string to be split
     * @param escapesSupported whether escapes using {@code \} are supported or not
     * @param strict           whether to reject malformed input instead of accepting it
     * @return a list of separate, unquoted arguments
     * @throws IllegalArgumentException in strict mode for NUL, an unterminated quote, or a dangling enabled escape
     */
    @NotNull
    public static List<String> splitCommandLine(@NotNull String input, boolean escapesSupported, boolean strict) {
        final List<String> arguments = new ArrayList<>();
        final StringBuilder argument = new StringBuilder();
        CommandLineState state = CommandLineState.NONE;
        boolean escaped = false;

        for (int index = 0; index < input.length(); index++) {
            final char ch = input.charAt(index);
            final char quote = state == CommandLineState.SINGLE_QUOTE ? '\'' : '"';

            if (strict && ch == '\0') {
                throw new IllegalArgumentException("Command line must not contain NUL");
            }

            if (escaped) {
                // Inside quotes, a backslash only escapes the matching quote or another backslash.
                if (state != CommandLineState.NORMAL && ch != quote && ch != '\\') {
                    argument.append('\\');
                }
                argument.append(ch);
                escaped = false;
                continue;
            }

            switch (state) {
                case NONE:
                case NORMAL:
                    if (ch == '\'') {
                        state = CommandLineState.SINGLE_QUOTE;
                    } else if (ch == '"') {
                        state = CommandLineState.DOUBLE_QUOTE;
                    } else {
                        if (ch == '\\' && escapesSupported) {
                            escaped = true;
                            state = CommandLineState.NORMAL;
                        } else if (!Character.isWhitespace(ch)) {
                            argument.append(ch);
                            state = CommandLineState.NORMAL;
                        } else if (state == CommandLineState.NORMAL) {
                            arguments.add(argument.toString());
                            argument.setLength(0);
                            state = CommandLineState.NONE;
                        }
                    }
                    break;
                case SINGLE_QUOTE:
                case DOUBLE_QUOTE:
                    if (ch == '\\' && escapesSupported) {
                        escaped = true;
                    } else if (ch == quote) {
                        state = CommandLineState.NORMAL;
                        break;
                    } else {
                        argument.append(ch);
                    }
                    break;
                default:
                    break;
            }
        }

        if (escaped) {
            if (strict) {
                throw new IllegalArgumentException("Dangling escape in command line");
            }
            argument.append('\\');
        }
        if (strict && (state == CommandLineState.SINGLE_QUOTE || state == CommandLineState.DOUBLE_QUOTE)) {
            throw new IllegalArgumentException("Unterminated quote in command line");
        }
        if (state != CommandLineState.NONE) {
            arguments.add(argument.toString());
        }

        return arguments;
    }

    @NotNull
    public static Path getWorkspacePath(@NotNull String workingDirectory, @NotNull String defaultAppWorkspaceName) {
        String customWorkspacePath = System.getenv(ENV_WORKSPACE_PATH);
        if (!CommonUtils.isEmpty(customWorkspacePath)) {
            // Custom location
            return Path.of(customWorkspacePath);
        }

        return Path.of(workingDirectory).resolve(defaultAppWorkspaceName);
    }

    @NotNull
    public static String getWorkingDirectory(@NotNull String subPath) {
        String customDataPath = System.getenv(ENV_DATA_PATH);
        if (!CommonUtils.isEmpty(customDataPath)) {
            // Custom location
            return Path.of(customDataPath).resolve(subPath).toAbsolutePath().toString();
        }

        // Detect default workspace location
        // Since 6.1.3 it is different for different OSes
        // Windows: %AppData%/DBeaverData
        // MacOS: ~/Library/DBeaverData
        // Linux: $XDG_DATA_HOME/DBeaverData
        String workingDirectory;
        if (isWindows()) {
            String appData = System.getenv("AppData");
            if (appData == null) {
                appData = System.getProperty(StandardConstants.ENV_USER_HOME);
            }
            workingDirectory = appData + "\\" + subPath;
        } else if (isMacOS()) {
            workingDirectory = System.getProperty(StandardConstants.ENV_USER_HOME) + "/Library/" + subPath;
        } else {
            // Linux
            String dataHome = System.getProperty("XDG_DATA_HOME");
            if (dataHome == null) {
                dataHome = System.getProperty(StandardConstants.ENV_USER_HOME) + "/.local/share";
            }
            String badWorkingDir = dataHome + "/." + subPath;
            String goodWorkingDir = dataHome + "/" + subPath;
            if (!new File(goodWorkingDir).exists() && new File(badWorkingDir).exists()) {
                // Let's use bad working dir if it exists (#6316)
                workingDirectory = badWorkingDir;
            } else {
                workingDirectory = goodWorkingDir;
            }
        }
        return workingDirectory;
    }

    // Extraction from Eclipse source to support old and new API versions
    // Activator.getLocalization became static after 2023-09
    @NotNull
    public static ResourceBundle getBundleLocalization(@NotNull Bundle bundle, @NotNull String locale) throws MissingResourceException {
        Activator activator = Activator.getDefault();
        if (activator == null) {
            throw new MissingResourceException(CommonMessages.activator_resourceBundleNotStarted,
                bundle.getSymbolicName(), ""); //$NON-NLS-1$
        }
        ServiceCaller<BundleLocalization> localizationTracker;
        try {
            localizationTracker = BeanUtils.getFieldValue(activator, "localizationTracker");
        } catch (Throwable e) {
            throw new MissingResourceException(
                "Resource bundle '" + bundle.getSymbolicName() + "' not found for locale " + locale,
                bundle.getSymbolicName(),
                e.getMessage());
        }
        BundleLocalization location = localizationTracker.current().orElse(null);
        ResourceBundle result = null;
        if (location != null)
            result = location.getLocalization(bundle, locale);
        if (result == null)
            throw new MissingResourceException(
                "Resource bundle '" + bundle.getSymbolicName() + "' not found for locale " + locale,
                bundle.getSymbolicName(),
                ""); //$NON-NLS-1$
        return result;
    }

    public static <T> void executeJobsForEach(
        @NotNull Collection<? extends T> objects,
        @NotNull DBRRunnableParametrizedWithProgress<? super T> task
    ) throws DBException {
        Map<T, Throwable> errors = Collections.synchronizedMap(new LinkedHashMap<>());
        JobGroup jobGroup = new JobGroup("executeJobsForEach:" + objects, 10, 1);
        for (T object : objects) {
            AbstractJob job = new AbstractJob("Execute for " + object) {
                {
                    setSystem(true);
                    setUser(false);
                }

                @NotNull
                @Override
                protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                    if (!monitor.isCanceled()) {
                        try {
                            task.run(monitor, object);
                        } catch (Throwable e) {
                            errors.put(object, e);
                            log.debug(e);
                        }
                    }
                    return Status.OK_STATUS;
                }
            };
            job.setJobGroup(jobGroup);
            job.schedule();
        }
        try {
            while (!jobGroup.join(50, new NullProgressMonitor())) {
                DBWorkbench.getPlatformUI().readAndDispatchEvents();
            }
        } catch (InterruptedException e) {
            // ignore
        }
        if (!errors.isEmpty()) {
            Throwable firstError = errors.values().iterator().next();
            if (firstError instanceof DBException dbe) {
                throw dbe;
            }
            throw new DBException("Error executing task", firstError);
        }
    }

    @Nullable
    public static String getSystemPropertyIgnoreCase(@NotNull String key) {
        final Properties props = System.getProperties();

        for (String name : props.stringPropertyNames()) {
            if (name.equalsIgnoreCase(key)) {
                return props.getProperty(key);
            }
        }

        return null;
    }

    @Nullable
    public static String getSystemEnvIgnoreCase(@NotNull String key) {
        final Map<String, String> env = System.getenv();

        for (Map.Entry<String, String> entry : env.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(key)) {
                return entry.getValue();
            }
        }

        return null;
    }

    /**
     * Instantiates service and return reference.
     * Late service activation is needed to avoid double entrance in service instantiation.
     * Service initialization may be a very long process with a lot of side effects. But we must init service reference asap.
     * *
     * FIXME: Generally it is not a brilliant solution. We should think about redesigning service init, it should be fast and with no side effects.
     */
    @NotNull
    public static <T> BundleServiceRef<T> getBundleService(@NotNull Class<T> theClass, boolean required) throws IllegalStateException {
        Bundle bundle = FrameworkUtil.getBundle(theClass);
        BundleContext bundleContext = bundle.getBundleContext();
        ServiceReference<T> serviceReference = bundleContext.getServiceReference(theClass);
        if (serviceReference == null) {
            if (required) {
                throw new IllegalStateException("Service '" + theClass.getName() + "' is not registered");
            }
            return new BundleServiceRef<>(null, null);
        }
        T service = bundleContext.getService(serviceReference);
        Runnable initializer = null;
        if (service == null) {
            if (required) {
                throw new IllegalStateException("Service '" + theClass.getName() + "' implementation not found");
            }
        } else {
            initializer = RuntimeUtils.injectComponentReferences(service);
        }

        return new BundleServiceRef<>(service, initializer);
    }

    @Nullable
    public static Runnable injectComponentReferences(@NotNull Object object) {
        List<Runnable> initializers = new ArrayList<>();
        Class<?> aClass = object.getClass();
        for (Field field : aClass.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            ComponentReference refAnno = field.getAnnotation(ComponentReference.class);
            if (refAnno != null) {
                Class<?> serviceClass = refAnno.service();
                if (serviceClass == Object.class) {
                    serviceClass = field.getType();
                }
                try {
                    Object fieldValue = field.get(object);
                    if (fieldValue == null) {
                        BundleServiceRef<?> bundleServiceRef = getBundleService(serviceClass, refAnno.required());
                        Object bundleService = bundleServiceRef.service();
                        bundleServiceRef.initializeService();
                        field.setAccessible(true);
                        field.set(object, bundleService);

                        if (bundleService != null && !CommonUtils.isEmpty(refAnno.postProcessMethod())) {
                            initializers.add(() -> {
                                try {
                                    Method postProcessMethod = bundleService.getClass().getDeclaredMethod(refAnno.postProcessMethod());
                                    postProcessMethod.setAccessible(true);
                                    postProcessMethod.invoke(bundleService);
                                } catch (Exception e) {
                                    if (e instanceof InvocationTargetException ite && ite.getTargetException() instanceof RuntimeException re) {
                                        throw re;
                                    }
                                    throw new IllegalStateException(e);
                                }
                            });
                        }
                    }
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        if (!initializers.isEmpty()) {
            return () -> {
                for (Runnable initializer : initializers) {
                    initializer.run();
                }
            };
        }
        return null;
    }

    // Returns plugin state folder and do not create it (as default Eclipse function does)
    public static Path getPluginStateLocation(Plugin plugin) {
        return InternalPlatform.getDefault().getStateLocation(plugin.getBundle(), false).toPath();
    }

    /**
     * Debounces the execution of a runnable by the specified delay.
     * <p>
     * If the returned runnable is called multiple times within the
     * delay period, only the last call will be executed after the delay.
     *
     * @param runnable the runnable to debounce
     * @param delay    the delay duration
     * @return a debounced runnable
     */
    @NotNull
    public static Runnable debounce(@NotNull Runnable runnable, @NotNull Duration delay) {
        var job = new AbstractJob("Debouncer[" + runnable + "]") {
            @NotNull
            @Override
            protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                runnable.run();
                return Status.OK_STATUS;
            }
        };
        job.setUser(false);
        job.setSystem(true);
        return () -> {
            job.cancel();
            job.schedule(delay);
        };
    }

    private enum CommandLineState {
        NONE,
        NORMAL,
        SINGLE_QUOTE,
        DOUBLE_QUOTE
    }

    private static class MonitoringTask implements DBRRunnableWithProgress {
        private final DBRRunnableWithProgress task;
        volatile boolean finished;

        private MonitoringTask(DBRRunnableWithProgress task) {
            this.task = task;
        }

        @Override
        public void run(DBRProgressMonitor monitor) throws InvocationTargetException, InterruptedException {
            try {
                task.run(monitor);
            } finally {
                finished = true;
            }
        }
    }
}
