# Shared plugin.xml localization

The model bundle adds cross-bundle message references to Eclipse extension declarations:

```xml
<page name="%org.example.shared/settings" ... />
```

`settings` is read from the localization files selected by the **target** bundle's
`Bundle-Localization` manifest header. The contributing bundle does not need its own
properties file. Use the actual bundle symbolic name, not a Java package name.

Ordinary `%key` references retain their existing behavior. An exact local key takes
precedence, including a key containing `/`. Equinox's locale fallback, `%%` escaping,
and `%key Default text` fallback still apply. Missing bundles and keys behave like
ordinary missing localization keys. Property values are returned literally: they
are not recursively expanded as references.

Targets must be resolved, but need not be active and are not activated by lookup.
Declare a dependency on the shared bundle to ensure it is available and resolved.
If several resolved versions have the same symbolic name, the highest version is
used (lowest bundle ID breaks ties).

Bundle lookup results, including misses, are cached by symbolic name across
resource bundles and locales. Synchronous bundle lifecycle events invalidate the
affected entries; updates clear the cache because they can change symbolic names.
Ordinary local keys do not access the bundle lookup cache or scan installed bundles.

## Startup and compatibility

`org.jkiss.dbeaver.model` must start eagerly at level **1**, before the level-2 common runtime
and declarative services can activate `org.eclipse.equinox.registry`.
Product descriptors declare this explicitly:

```xml
<plugin id="org.jkiss.dbeaver.model" autoStart="true" startLevel="1"/>
```

Declarative services must start later, at level 2 or above. The Tycho test runner
declares the same model start level explicitly. The IDEA launch generator reads
the product configuration, so regenerate the workspace after changing it.
Other launch environments must configure the same startup order.
The manifest retains lazy activation so existing development launches can still
start the model on class loading and provide its bundle context. Lazy activation
alone is too late for translating the registry's initial shared references:
those launches still need explicit eager autostart for this localization feature.
The model uses a plain OSGi activator that installs localization without initializing
Eclipse runtime or model services. It must not extend Eclipse's `Plugin` class or
call platform services during startup, as that can activate the registry too early.

The implementation decorates Equinox's `BundleLocalization` service. Equinox pins
the original at `Integer.MAX_VALUE` ranking, so a standard OSGi service `FindHook`
hides that original reference from bundle lookups, including the model's own.
The decorator retains
the original service for delegation. The system bundle's lookups are unaffected,
as required by OSGi.

This is Equinox-specific: `BundleLocalization` is marked `@noimplement`, so
compatibility must be checked when updating Eclipse. It does not customize OSGi
manifest-header localization or Java `NLS` classes.

Run once with `-clean` after enabling this mechanism in an existing installation,
and after changing shared translations if dependent registry entries are cached.
Live refresh of previously translated extension attributes is not supported.

When installed into an existing Eclipse IDE, DBeaver does not control the host's
registry startup. Do not use shared XML references in contributions that must work
in that environment. Standard confirmation toggles use `toggleMessage="default"`:
`ConfirmationDialog` reads the model's `confirm.dontAskAgain` directly when the
dialog opens, so these labels remain localized even if the registry started first.

PDE's localization validator does not understand cross-bundle references.
