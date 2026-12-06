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
package org.jkiss.dbeaver.ext.mysql.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.mysql.MySQLConstants;
import org.jkiss.dbeaver.model.access.DBAPrivilege;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCDataSource;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.utils.CommonUtils;

import java.sql.ResultSet;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.ResourceBundle;

/**
 * MySQLPrivilege
 */
public class MySQLPrivilege implements DBAPrivilege
{
    private static final Log log = Log.getLog(MySQLPrivilege.class);

    public static final String GRANT_PRIVILEGE = "Grant Option";
    public static final String ALL_PRIVILEGES = "All Privileges";

    public static final Map<String, String> BAD_PRIV_NAME_MAP = new HashMap<>();

    static {
        BAD_PRIV_NAME_MAP.put("Delete versioning rows", "Delete history");
    }

    // Descriptions of the privileges the server reports without a comment
    private static final String DESCRIPTIONS_BUNDLE = "org.jkiss.dbeaver.ext.mysql.model.MySQLPrivilegeDescriptions";

    public enum Kind {
        OBJECTS,
        DDL,
        ADMIN,
        MISC
    }

    private final MySQLDataSource dataSource;
    private final String name;
    private final String context;
    private final String comment;
    private final Kind kind;
    
    public MySQLPrivilege(@NotNull MySQLDataSource dataSource, @NotNull String context, @NotNull ResultSet resultSet) {
        this.dataSource = dataSource;
        this.name = JDBCUtils.safeGetString(resultSet, "privilege");
        this.context = context;
        this.comment = JDBCUtils.safeGetString(resultSet, "comment");

        if (context.contains("Admin") || context.contains("server") || context.contains("Server")) {
            kind = Kind.ADMIN;
        } else if (context.contains("Databases")) {
            kind = Kind.DDL;
        } else if (context.contains("Tables")) {
            kind = Kind.OBJECTS;
        } else {
            kind = Kind.MISC;
        }
    }

    public MySQLPrivilege(MySQLDataSource dataSource, String name, String context, String comment, Kind kind) {
        this.dataSource = dataSource;
        this.name = name;
        this.context = context;
        this.comment = comment;
        this.kind = kind;
    }

    public Kind getKind()
    {
        return kind;
    }

    /**
     * MariaDB allows granting EVENT on a database, although SHOW PRIVILEGES reports its context as "Server Admin".
     * MySQL supports EVENT only at the global level.
     */
    public boolean isApplicableToDatabase()
    {
        if (kind != Kind.ADMIN) {
            return true;
        }
        return dataSource != null
            && dataSource.isMariaDB()
            && name.equalsIgnoreCase(MySQLConstants.PRIVILEGE_EVENT_NAME);
    }

    @NotNull
    @Override
    @Property(viewable = true, order = 1)
    public String getName() {
        return name;
    }

    public String getFixedPrivilegeName() {
        String fixedName = BAD_PRIV_NAME_MAP.get(name);
        if (fixedName != null) {
            return fixedName;
        }
        return name;
    }

    @Property(viewable = true, order = 2)
    public String getContext()
    {
        return context;
    }

//    @Property(name = "Description", viewable = true, order = 100)
    @Nullable
    @Override
    public String getDescription() {
        return CommonUtils.isEmpty(comment) ? getDefaultDescription(name) : comment;
    }

    /**
     * MySQL 8.0+ reports dynamic privileges (BACKUP_ADMIN, ROLE_ADMIN, ...) without a comment
     */
    @Nullable
    static String getDefaultDescription(@Nullable String privilegeName) {
        if (CommonUtils.isEmpty(privilegeName)) {
            return null;
        }
        try {
            ResourceBundle bundle = ResourceBundle.getBundle(DESCRIPTIONS_BUNDLE, Locale.getDefault(), MySQLPrivilege.class.getClassLoader());
            String key = privilegeName.toUpperCase(Locale.ENGLISH);
            return bundle.containsKey(key) ? bundle.getString(key) : null;
        } catch (MissingResourceException e) {
            log.debug("Privilege descriptions not found", e);
            return null;
        }
    }

    @Override
    public DBSObject getParentObject() {
        return dataSource;
    }

    @NotNull
    @Override
    public JDBCDataSource getDataSource() {
        return dataSource;
    }

    @Override
    public boolean isPersisted()
    {
        return true;
    }

    public boolean isGrantOption()
    {
        return name.equalsIgnoreCase(GRANT_PRIVILEGE);
    }

    @Override
    public String toString() {
        return name;
    }
}
