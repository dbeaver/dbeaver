/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2027 DBeaver Corp and others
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
package org.jkiss.dbeaver.ui.app.standalone.update;

import org.eclipse.core.runtime.*;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.equinox.p2.core.IProvisioningAgent;
import org.eclipse.equinox.p2.engine.IProfile;
import org.eclipse.equinox.p2.engine.IProfileRegistry;
import org.eclipse.equinox.p2.engine.ProvisioningContext;
import org.eclipse.equinox.p2.engine.query.UserVisibleRootQuery;
import org.eclipse.equinox.p2.metadata.IArtifactKey;
import org.eclipse.equinox.p2.metadata.IInstallableUnit;
import org.eclipse.equinox.p2.operations.InstallOperation;
import org.eclipse.equinox.p2.query.QueryUtil;
import org.eclipse.equinox.p2.ui.ProvisioningUI;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.ui.IWorkbenchWindow;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.app.standalone.internal.CoreApplicationMessages;
import org.jkiss.dbeaver.ui.internal.UIMessages;
import org.jkiss.dbeaver.utils.RuntimeUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Restore user roots after p2 resets the shared profile, independently of product update checks. */
final class ExtensionMigration extends AbstractJob {
    private static final Log log = Log.getLog(ExtensionMigration.class);
    private static final String BASE_IU = "org.eclipse.equinox.p2.base";
    private static final String SKIPPED = "org.jkiss.dbeaver.extensions.skipped";
    private static final String PENDING = "org.jkiss.dbeaver.extensions.pending";
    private static final String OFFICE_FEATURE = "org.jkiss.dbeaver.ext.office.feature.feature.group";
    private static boolean scheduled;

    private ExtensionMigration() {
        super(CoreApplicationMessages.dialog_restore_extensions_title);
        setSystem(true);
    }

    // Workbench window initializers run on the UI thread, once per window.
    static void checkOnce() {
        if (!scheduled && Platform.getConfigurationLocation().getParentLocation() != null
            && !Boolean.getBoolean("eclipse.p2.skipMigrationWizard")) {
            scheduled = true;
            new ExtensionMigration().schedule(Duration.ofSeconds(5));
        }
    }

    @NotNull
    @Override
    protected IStatus run(@NotNull DBRProgressMonitor monitor) {
        if (monitor.isCanceled() || DBWorkbench.getPlatform().isShuttingDown()) {
            return Status.CANCEL_STATUS;
        }
        try {
            // Avoid starting p2 or creating a user profile for users who never installed extensions.
            var configuration = RuntimeUtils.getLocalPathFromURL(Platform.getConfigurationLocation().getURL());
            if (!Files.isDirectory(configuration.resolveSibling("p2/org.eclipse.equinox.p2.engine/profileRegistry"))) {
                return Status.OK_STATUS;
            }
            ProvisioningUI ui = ProvisioningUI.getDefaultUI();
            IProvisioningAgent agent = ui.getSession().getProvisioningAgent();
            if (agent == null || agent.getService(IProvisioningAgent.SHARED_BASE_AGENT) == null) {
                return Status.OK_STATUS;
            }
            IProfileRegistry registry = agent.getService(IProfileRegistry.class);
            if (registry == null) {
                return Status.OK_STATUS;
            }
            IProfile current = registry.getProfile(ui.getProfileId());
            if (current == null) {
                return Status.OK_STATUS;
            }
            String id = current.getProfileId();
            IProfile previous = findPreviousProfile(registry, current);
            if (previous == null) {
                return Status.OK_STATUS;
            }
            List<IInstallableUnit> missing = new ArrayList<>();
            IProgressMonitor progress = RuntimeUtils.getNestedMonitor(monitor);
            for (IInstallableUnit unit : previous.query(new UserVisibleRootQuery(), progress)) {
                if (monitor.isCanceled()) {
                    return Status.CANCEL_STATUS;
                }
                if (!Boolean.parseBoolean(previous.getInstallableUnitProperty(unit, BASE_IU))
                    && !OFFICE_FEATURE.equals(unit.getId()) // XLSX export is now part of data transfer.
                    && current.available(QueryUtil.createIUQuery(unit.getId()), progress).isEmpty()) {
                    missing.add(unit);
                }
            }
            if (monitor.isCanceled()) {
                return Status.CANCEL_STATUS;
            }
            if (missing.isEmpty() || UIUtils.getDisplay().syncCall(() -> offerRestore(ui, previous, missing))) {
                return registry.setProfileStateProperty(id, current.getTimestamp(), SKIPPED, Boolean.TRUE.toString());
            }
            return registry.setProfileStateProperty(id, current.getTimestamp(), PENDING, Long.toString(previous.getTimestamp()));
        } catch (OperationCanceledException e) {
            return Status.CANCEL_STATUS;
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot check for extensions from the previous installation", e);
        }
        return Status.OK_STATUS;
    }

    @Nullable
    private static IProfile findPreviousProfile(@NotNull IProfileRegistry registry, @NotNull IProfile current) {
        String id = current.getProfileId();
        // A successful install or subsequent uninstall produces another snapshot. Never replay
        // older roots over those choices. Failed or cancelled operations can be retried.
        Map<String, String> state = registry.getProfileStateProperties(id, current.getTimestamp());
        if (!IProfile.STATE_SHARED_INSTALL_VALUE_NEW.equals(state.get(IProfile.STATE_PROP_SHARED_INSTALL))
            || state.containsKey(SKIPPED)) {
            return null;
        }
        long reset = registry.getProfileStateProperties(id, IProfile.STATE_PROP_SHARED_INSTALL).entrySet().stream()
            .filter(entry -> IProfile.STATE_SHARED_INSTALL_VALUE_BEFOREFLUSH.equals(entry.getValue()))
            .mapToLong(entry -> Long.parseLong(entry.getKey()))
            .filter(timestamp -> timestamp < current.getTimestamp())
            .max().orElse(-1);
        if (reset < 0) {
            return null;
        }
        // Preserve a deferred restore across another upgrade, without duplicating p2's list of roots.
        Map<String, String> beforeReset = registry.getProfileStateProperties(id, reset);
        if (beforeReset.containsKey(SKIPPED)) {
            return null;
        }
        String pending = beforeReset.get(PENDING);
        return registry.getProfile(id, pending == null ? reset : Long.parseLong(pending));
    }

    // Only an explicit Skip all dismisses the proposal permanently for this profile state.
    private static boolean offerRestore(
        @NotNull ProvisioningUI ui,
        @NotNull IProfile previous,
        @NotNull List<IInstallableUnit> missing
    ) {
        IWorkbenchWindow window = UIUtils.findActiveWorkbenchWindow();
        if (DBWorkbench.getPlatform().isShuttingDown() || window == null || window.getShell() == null
            || window.getShell().isDisposed() || ui.hasScheduledOperations()) {
            return false;
        }
        String names = missing.stream()
            .map(unit -> Objects.requireNonNullElse(unit.getProperty(IInstallableUnit.PROP_NAME, null), unit.getId()))
            .sorted().collect(Collectors.joining("\n"));
        int answer = new MessageDialog(
            window.getShell(), CoreApplicationMessages.dialog_restore_extensions_title, null,
            CoreApplicationMessages.dialog_restore_extensions_message + "\n\n" + names,
            MessageDialog.QUESTION, 0, UIMessages.tooltip_restore, CoreApplicationMessages.dialog_version_update_not_now,
            UIMessages.button_skip_all
        ).open();
        if (answer == 0) {
            Job restore = Job.create(CoreApplicationMessages.dialog_restore_extensions_title, monitor -> {
                resolveAndReview(monitor, ui, previous, missing);
            });
            restore.setUser(true);
            restore.schedule();
        }
        return answer == 2;
    }

    private static void resolveAndReview(
        @NotNull IProgressMonitor monitor,
        @NotNull ProvisioningUI ui,
        @NotNull IProfile previous,
        @NotNull List<IInstallableUnit> missing
    ) {
        SubMonitor progress = SubMonitor.convert(monitor, 100);
        IProvisioningAgent agent = ui.getSession().getProvisioningAgent();
        ProvisioningContext context = new ProvisioningContext(agent);
        context.setExtraInstallableUnits(cachedUnits(progress.split(10), previous, agent));
        var metadata = context.getMetadata(progress.split(30));
        List<IInstallableUnit> selected = new ArrayList<>();
        SubMonitor search = progress.split(10).setWorkRemaining(missing.size());
        for (IInstallableUnit old : missing) {
            // Release sites may replace the old version. Only consider updates declared by p2.
            IInstallableUnit latest = old;
            for (IInstallableUnit candidate : metadata.query(QueryUtil.createIUQuery(old.getId()), search.split(1))) {
                if (candidate.getVersion().compareTo(latest.getVersion()) > 0
                    && candidate.getUpdateDescriptor() != null && candidate.getUpdateDescriptor().isUpdateOf(old)) {
                    latest = candidate;
                }
            }
            selected.add(latest);
        }
        InstallOperation operation = resolve(progress.split(30), ui, context, selected);
        if (operation.getResolutionResult().matches(IStatus.ERROR) && !selected.equals(missing)) {
            // A newer release may require a newer platform. Try the previously installed versions.
            operation = resolve(progress.split(20), ui, context, missing);
            selected = missing;
        }
        if (!monitor.isCanceled()) {
            review(ui, selected, operation);
        }
    }

    @NotNull
    private static List<IInstallableUnit> cachedUnits(
        @NotNull IProgressMonitor monitor,
        @NotNull IProfile previous,
        @NotNull IProvisioningAgent agent
    ) {
        // The profile also contains the old platform. Only supply metadata for artifacts
        // in the user's bundle pool and the groups that describe them.
        String pool = previous.getProperty(IProfile.PROP_CACHE);
        if (pool == null) {
            return List.of();
        }
        SubMonitor progress = SubMonitor.convert(monitor, 3);
        ProvisioningContext local = new ProvisioningContext(agent);
        local.setArtifactRepositories(Path.of(pool).toUri());
        Set<IArtifactKey> keys = local.getArtifactKeys(progress.split(1))
            .query(QueryUtil.createMatchQuery(IArtifactKey.class, "true"), progress.split(1)).toSet();
        return previous.query(QueryUtil.createIUAnyQuery(), progress.split(1)).toSet().stream()
            .filter(unit -> !Boolean.parseBoolean(previous.getInstallableUnitProperty(unit, BASE_IU)))
            .filter(unit -> !unit.getArtifacts().isEmpty() || QueryUtil.isGroup(unit))
            .filter(unit -> keys.containsAll(unit.getArtifacts()))
            .toList();
    }

    @NotNull
    private static InstallOperation resolve(
        @NotNull IProgressMonitor monitor,
        @NotNull ProvisioningUI ui,
        @NotNull ProvisioningContext context,
        @NotNull List<IInstallableUnit> selected
    ) {
        InstallOperation operation = ui.getInstallOperation(selected, null);
        operation.setProvisioningContext(context);
        if (operation.resolveModal(monitor).matches(IStatus.CANCEL)) {
            throw new OperationCanceledException();
        }
        return operation;
    }

    private static void review(
        @NotNull ProvisioningUI ui,
        @NotNull List<IInstallableUnit> selected,
        @NotNull InstallOperation operation
    ) {
        UIUtils.asyncExec(() -> {
            if (!DBWorkbench.getPlatform().isShuttingDown() && UIUtils.findActiveWorkbenchWindow() != null
                && !ui.hasScheduledOperations()) {
                // Let p2 handle selection, conflicts, license acceptance, trust and restart.
                ui.openInstallWizard(selected, operation, null);
            }
        });
    }
}
