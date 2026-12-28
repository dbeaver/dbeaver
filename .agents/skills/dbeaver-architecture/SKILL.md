---
name: dbeaver-architecture
description: Use before planning, implementing, or reviewing shared/base model changes, architectural refactorings, redesigns, or major features in DBeaver Desktop, CloudBeaver, or dbvr. Also use when changing OSGi bundle boundaries, lazy activation, extension points, cross-product APIs, or the execution and cancellation model.
---

# DBeaver architecture

## Before choosing a design

1. Read the owning repository's `AGENTS.md` and `project.deps` where present. Find sibling repositories under `DBEAVER_DEV_HOME` (the parent of `dbeaver`). Trace the user action, API, or command through its adapter, model API, implementation, and registration. For shared changes, inspect callers and implementors in affected products, including commercial variants when available. Record unverified consumers if checkouts are missing.
2. Find an analogous feature. Search by public interface, extension ID, and behavior; read the registry or descriptor and representative callers. For a UI change, also search for an existing control or complete interaction in that product. Establish which bundle or package already owns the behavior.
3. Identify the contracts to preserve: exported Java APIs and SPI implementors, extension IDs and attributes, persisted connection/project/settings data, GraphQL schema, and CLI flags, output, and exit status as applicable. Plan for compatibility when products or plugins can update independently.
4. Describe the proposed owner and dependency direction, existing abstractions to reuse, activation and execution lifecycle, and affected products. Prefer the smallest design that delivers the change. Add an SPI, service, or bundle only when an actual boundary or independent contribution needs it.

## Shared model and product boundaries

- Keep database behavior in the owning headless model, driver, or feature bundle. Model code must not depend on SWT, JFace, Eclipse UI, CloudBeaver web/session types, or CLI types. Desktop actions, GraphQL services, and CLI commands adapt the feature to their environment and keep presentation, user input, and transport-specific policy at that boundary.
- Use shared contracts and explicit context. `DBWorkbench` provides access to `DBPPlatform` and registered services where that is the existing seam. Prefer a workspace, project, registry, container, or execution context already supplied by the caller over a global lookup. `DBWorkbench.getPlatform()` can initialize the platform; avoid calling it from static initializers or activators as a shortcut.
- Shared APIs describe capabilities. Extend the existing contract or use its established capability mechanism; put vendor SQL, metadata quirks, and JDBC work in the appropriate dialect or driver implementation. Avoid product-name or driver-name conditionals in shared code, casts to implementation classes, and a required new method on a widely implemented interface without a compatibility plan.
- Compare `org.jkiss.dbeaver.ext.postgresql` with `org.jkiss.dbeaver.ext.postgresql.ui` for model/UI ownership. For an example spanning products, trace `org.jkiss.dbeaver.data.transfer` and its `DataTransferRegistry` into the Desktop `DataTransferWizard`, CloudBeaver's data transfer service, and dbvr's `SQLCommand`. Reuse the headless engine at each entry point rather than calling one product's adapter from another.

### Existing model abstractions

Start in `plugins/org.jkiss.dbeaver.model`. Follow callers into `org.jkiss.dbeaver.registry`, `org.jkiss.dbeaver.model.jdbc`, `org.jkiss.dbeaver.model.sql`, and the owning feature or driver bundle.

| Area | Where to start |
| --- | --- |
| Platform and connections (`DBP*`) | `DBPApplication`, `DBPPlatform`, `DBPProject`, `DBPDataSourceRegistry`; use the project registry for persisted connections. Distinguish `DBPDataSourceContainer` (configured connection and lifecycle) from `DBPDataSource` (database capabilities). |
| Metadata (`DBS*`) | `DBSObject`, `DBSTable`, `DBSSchema`; follow the driver's cache and invalidation pattern (e.g. `JDBCStructCache`) rather than querying catalogs from an adapter or building a second metadata cache. |
| Execution (`DBC*`) | `DBCExecutionContext`, `DBCSession`, `DBCStatement`, `DBCExecutionPurpose`; use the caller's context so transaction and connection ownership are preserved. Follow `DBUtils` and nearby execution code for opening sessions and releasing owned statements and results. |
| Data and SQL (`DBD*`, `SQL*`) | `DBDValueHandler` for value conversion and formatting, `DBDDataFilter` for filters, and `SQLDialect`, `SQLQuery`, and the existing SQL parser/generator for dialect-aware SQL. |
| Navigation, edits, and settings | `DBNModel` for the navigator model, `DBECommandContext` for the existing object editing flow, `DBPPreferenceStore` for preferences. Preserve the existing scope, refresh/invalidation behavior, and persisted keys. |
| Runtime (`DBR*`) | `DBRProgressMonitor`, `DBRRunnableWithProgress`, `DBRRunnableContext`, `AbstractJob`, and `RuntimeUtils`; preserve cancellation and let the caller decide how to run and present the operation. |

### Product adapters

- **DBeaver Desktop:** Follow the owning UI bundle's handler, editor, dialog, or wizard registration. Use its model APIs for database operations. Keep enablement, selection, progress presentation, and SWT updates in the UI layer. `SQLEditor` and `SQLQueryJob` show how the Desktop SQL editor coordinates execution; the editor's job is not a shared API.
- **CloudBeaver server:** Start under `cloudbeaver/server/bundles`. Follow a service's `plugin.xml`, `schema/*.graphqls`, binding, and implementation (e.g. `WebServiceBindingSQL` → `WebServiceSQL`). Resolve resources through the existing `WebSession` and project context and enforce the service's authorization rules before invoking the shared model. For async operations, follow the session task lifecycle and cancellation semantics; never cache session or user state in a process-wide singleton. Preserve released GraphQL contracts under CloudBeaver's `AGENTS.md`.
- **CloudBeaver web:** Find the owning `webapp/packages/plugin-*` and check `core-*` public APIs and existing registration seams before adding behavior. Register services and bootstraps through `src/module.ts`; keep package dependencies acyclic and directed from feature plugins toward core. Use `core-sdk` operations and regenerate the SDK if the API changes. Follow the owning frontend instructions and skills for product composition and verification.
- **dbvr CLI:** Start under `dbvr/bundles`. Follow `CLIApplicationBase` and existing picocli commands such as `SQLCommand`; inspect the `org.jkiss.dbeaver.commandLine` contributions in `plugin.xml` and reuse `CLIConnectionUtils` where appropriate. Keep argument parsing, logging, output formatting, and exit status in the command. Do not rely on dialogs or an interactive display from the shared model. Preserve output used by scripts, including the distinction between data and diagnostics.

## OSGi, extensions, and lazy activation

- Trace resolution, packaging, registration, and activation separately. `META-INF/MANIFEST.MF` defines bundle dependencies and exports; DBeaver bundle dependencies use `Require-Bundle` and the target platform supplies p2 dependencies. `build.properties` includes bundle content; `plugin.xml` and `schema/*.exsd` define extension registration and contracts. `features/*/feature.xml` and product/Tycho configuration determine what ships. A successful IDE compile does not prove a contribution is packaged or loadable in every product.
- Keep dependencies directed toward the owning API and keep implementation packages private where possible. Avoid dependency cycles, broad exports and `visibility:=reexport` added just to make a caller compile. Inspect the intended Desktop and headless feature sets before adding a required dependency or moving an exported class.
- Use an existing extension point or service registry when another bundle already contributes that kind of behavior. Add a new extension point only for a real contribution seam. Keep product-specific contributions in product-specific bundles and preserve extension IDs and schema compatibility. A local helper needs no extension point.
- `Bundle-ActivationPolicy: lazy` delays activation under the framework's lazy-start policy; it does not make initializers or extension construction cheap. Keep discovery metadata-only where possible. For example, `DataSourceProviderDescriptor` stores an `AbstractDescriptor.ObjectType` and creates the provider in `getInstance()`. Follow the owning registry's lazy-loading path; avoid loading contributor classes just to populate a list, instantiating every extension at startup, or using the caller's class loader to instantiate configured classes.
- Keep `BundleActivator.start()` and static initialization lightweight. Defer I/O, driver loading, and expensive initialization to first actual use or the product's established startup phase. Avoid activation chains and blocking waits between activators or while holding registry locks. Match listeners, services, and other owned resources to shutdown/disposal. Handle a missing optional contribution the same way as the surrounding registry.
- Check cold startup and first use separately. Verify that metadata discovery leaves unused providers inactive, the required provider works on demand, and headless products resolve and start without Desktop bundles.

## Progress, execution, and cancellation

- Put `DBRProgressMonitor monitor` first on long-running model methods. Pass the caller's monitor down to metadata, connection, and execution calls; do not silently replace it with `VoidProgressMonitor`. Adapt at the entry point when needed (e.g. `DefaultProgressMonitor` wraps Eclipse `IProgressMonitor`, and dbvr uses `LoggingProgressMonitor`).
- Own only the progress scope you start: pair `beginTask` and `done` even on failure. Use the existing subtask convention (`subTask`, or `SubTaskProgressMonitor` when the nested operation manages its own task). Check `isCanceled()` before expensive steps and during loops. For blocking database calls, follow existing statement/job cancellation and monitor blocking-object handling; polling cannot interrupt a call already blocked in the driver.
- Keep model operations callable synchronously. Let the caller schedule them with the existing job or runnable context: `AbstractJob` for general work, `DataSourceJob` where work participates in data-source task tracking, and the session task mechanism on the server when appropriate. Avoid raw threads, joining work on the SWT thread, or nesting a second independent job inside an operation that already has a progress scope.
- Use the matching execution purpose and existing transaction semantics. Close sessions, statements, and results you own on success, error, and cancellation; leave caller-owned resources open. Preserve `DBException` handling and the entry point's cancellation behavior. Check for disposal or stale state before applying async results. Use `UIUtils.asyncExec` or the existing UI helper for SWT updates.

## Reuse controls and workflows

Before creating or copying a widget, find a screen that already does the job and follow its construction, model binding, lifecycle, and public extension points. Reuse the complete interaction when it fits. If behavior differs, prefer composition or a narrow supported customization over a fork or a generic component built for hypothetical callers.

| Need | Existing places to look |
| --- | --- |
| Desktop dialogs, wizards, file/folder controls, loading | `org.jkiss.dbeaver.ui`: `UIUtils`, `ActiveWizardPage`, `TextWithOpenFile`, `TextWithOpenFolder`, `ProgressPageControl`, `LoadingJob`. |
| Desktop navigation and object lists | `org.jkiss.dbeaver.ui.navigator`: `DatabaseNavigatorTree`, `NavigatorUtils`, `DatabaseObjectListControl`. For connection editing, see `EditConnectionDialog` in `org.jkiss.dbeaver.ui.editors.connection`. |
| Desktop SQL and data views | `SQLSourceViewer` in `org.jkiss.dbeaver.ui.editors.sql`, `ResultSetViewer` in `org.jkiss.dbeaver.ui.editors.data`. Inspect their controllers and host contracts before embedding either. |
| CloudBeaver web UI | `webapp/common-react/@dbeaver/ui-kit` and `react-data-grid`, `webapp/packages/core-ui`, `core-dialogs`, `core-navigation-tree`, and feature packages such as `plugin-data-viewer`. Check existing dialogs, form parts, and registered actions before introducing equivalents. |

Reuse within the appropriate product and bundle direction. Share model behavior across clients and adapt presentation separately. Keep the existing selection, keyboard behavior, theming, localization, and disposal conventions when reusing a control.

## Verify the architecture change

- Exercise the normal entry point in each affected product. Test shared behavior in its owning headless test bundle when possible, and verify changed adapter behavior at the corresponding UI, GraphQL, or CLI boundary.
- Choose regression cases for the risks introduced: older settings or configurations, absent optional bundles, lazy first use, cancellation and cleanup, or request/session isolation. For model changes, include an alternate driver or headless consumer when that tests the boundary.
- For manifest or feature changes, check actual Tycho/OSGi product resolution and contribution loading, not just Java compilation. Use the owning repositories' build and test commands and report any affected product, edition, or runtime path you could not verify.
