# Eclipse Babel patcher

The `babel-patcher-maven-plugin:patch` goal adds translations from the sibling
`dbeaver-eclipse-babel/l10n/` checkout to Eclipse plugin and fragment JARs in
materialized desktop products.

Enable it explicitly when building a desktop product:

```text
../dbeaver-common/mvnw package -T 1C -f product/aggregate/pom.xml -Pproduct-dbeaver-ce,eclipse-babel
```

The same profile is inherited by DBeaver EE products. Without `-Peclipse-babel`,
neither the plugin module nor the patching execution is enabled.

With the profile enabled, Tycho materializes products in `prepare-package`, after
publishing the product metadata. Patching follows in the same phase, before any
`package`-phase product archives are created. Projects without a `.product` file
are skipped.

JAR patching uses Maven's configured concurrency, including within a single
product module. Use `-T 4` for up to four workers or `-T 1C` for one worker per
available processor; without `-T`, patching is serial. Concurrent patch goals
share the worker limit rather than creating a full thread pool for each module.
All submitted work finishes before the goal returns, including when a patch fails.

## Configuration

- `babel.translationsDirectory`: optional path to the `l10n/` directory. By
  default, the plugin finds the sibling `dbeaver-eclipse-babel/l10n/` checkout.
- `babel.productsDirectory`: defaults to `${project.build.directory}/products`.
  The plugin discovers `plugins/` directories across all materialized products,
  including macOS `.app/Contents/Eclipse/plugins/`.

All available languages are included, preserving resource paths and the `tw`
locale filenames. Bundle IDs are read from `Bundle-SymbolicName`; only JARs
matching the Eclipse plugin/fragment folders in `l10n/` are modified. Unlike the
legacy Ant task, there is no hardcoded bundle exclusion list.

UTF-8 sources are copied byte-for-byte without converting Unicode characters to
escapes. Existing resources with the same paths are replaced; unrelated entries
and bundle manifests are preserved.
JAR signature files are removed from modified bundles because replacing signed
resources would invalidate their signatures. Only materialized product copies
are patched, not the Maven/p2 dependency caches.

Run the focused plugin tests independently:

```text
../dbeaver-common/mvnw verify -f tools/maven/babel-patcher/pom.xml
```
