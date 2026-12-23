# JDBC write guard (JDK 25)

To enable the guard, add this option to the JVM that runs the JDBC driver
and restart the application:

```text
-javaagent:/absolute/path/to/jdbc-guard.jar
```

Keep the JAR name in sync with `Boot-Class-Path` in `MANIFEST.MF`. The agent
accepts no arguments. Remove the option and restart to disable it.

Only calls wrapped by `JDBCQueryScope` activate the checks. The matching JDBC
bundle is required; an older bundle will leave the guard inactive. Plain JDBC
service pools and connection setup outside the scope keep their usual access.
Raw JDBC calls, unwrapped getters, detached executor work, native I/O and
previously opened descriptors are outside the guard's coverage. Path checks
cannot prevent concurrent filesystem changes.

Keep `java.io.tmpdir` outside the installation and workspace. The agent creates
one private `jdbc-guard-*` directory there per JVM. Scoped temporary file and
directory APIs use it when the parent is omitted or is the system temp directory.
Explicit filenames in the shared system temp directory are blocked. Cleanup at
shutdown is best effort.

## Build and test

To build the agent directly, run these commands from `dbeaver/tools/jdbc-guard`
with `dbeaver-common` checked out alongside `dbeaver`:

```sh
javac -d target/agent -sourcepath ../../../dbeaver-common/modules/org.jkiss.utils/src/main/java src/*.java
jar --create --file target/jdbc-guard.jar --manifest MANIFEST.MF -C target/agent org/jkiss/dbeaver/jdbc/guard
```

For integration tests, compile the model and JDBC bundles with message resources.
Set `OSGI` to the Eclipse runtime classpath (including Equinox and OSGi),
and `H2` and `PG` to the H2 and PostgreSQL JDBC JAR paths.
The file test creates a symlink.

```sh
MODEL=../../plugins/org.jkiss.dbeaver.model
CP="target/test:$MODEL/target/classes:$MODEL.jdbc/target/classes:../../../dbeaver-common/modules/org.jkiss.utils/target/classes:$OSGI:$H2:$PG"
javac -cp "$CP" -d target/test -sourcepath ../../../dbeaver-common/modules/org.jkiss.utils/src/main/java integration/*.java
PKG=org.jkiss.dbeaver.model.impl.jdbc.exec
java -cp "$CP" "$PKG.QueryScopeTest" without-agent
java -javaagent:target/jdbc-guard.jar -cp "$CP" "$PKG.QueryScopeTest"
java -javaagent:target/jdbc-guard.jar -cp "$CP" "$PKG.FileOperationsTest"
java -javaagent:target/jdbc-guard.jar -cp "$CP" "$PKG.PgTempTest"
```
