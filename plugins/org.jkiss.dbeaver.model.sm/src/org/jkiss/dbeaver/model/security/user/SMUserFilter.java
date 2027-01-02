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
package org.jkiss.dbeaver.model.security.user;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBPNamedObject;
import org.jkiss.dbeaver.model.DBPPage;

import java.util.Set;

public class SMUserFilter {
    public enum SortField implements DBPNamedObject {
        USER_ID("userId"),
        ENABLED("enabled"),
        LAST_LOGIN("lastLoginTime");

        @NotNull
        private final String name;

        SortField(@NotNull String name) {
            this.name = name;
        }

        @NotNull
        @Override
        public String getName() {
            return name;
        }
    }

    @Nullable
    private SortOrder<SortField> sort;
    @Nullable
    private String userIdMask;
    @Nullable
    private Boolean enabledState;
    @Nullable
    private Set<String> authRoles;
    private boolean includeLinkedProviders;
    @Nullable
    private String orderField;
    @Nullable
    private Boolean ascending = true;

    @NotNull
    private DBPPage page;

    public SMUserFilter(@NotNull DBPPage page) {
        this.userIdMask = null;
        this.enabledState = null;
        this.page = page;
    }

    public SMUserFilter(@Nullable String userIdMask, @Nullable Boolean enabledState, @NotNull DBPPage page) {
        this.userIdMask = userIdMask;
        this.enabledState = enabledState;
        this.page = page;
    }

    @Nullable
    public String getUserIdMask() {
        return userIdMask;
    }

    @Nullable
    public Boolean getEnabledState() {
        return enabledState;
    }

    @Nullable
    public Set<String> getAuthRoles() {
        return authRoles;
    }

    public void setAuthRoles(@Nullable Set<String> authRoles) {
        this.authRoles = authRoles;
    }

    public boolean isIncludeLinkedProviders() {
        return includeLinkedProviders;
    }

    public void setIncludeLinkedProviders(boolean includeLinkedProviders) {
        this.includeLinkedProviders = includeLinkedProviders;
    }

    @Nullable
    public SortOrder<SortField> getSort() {
        return sort;
    }

    public void setSort(@Nullable SortOrder<SortField> sort) {
        this.sort = sort;
    }

    @NotNull
    public DBPPage getPage() {
        return page;
    }

    public void setPage(@NotNull DBPPage page) {
        this.page = page;
    }

    public void setUserIdMask(@Nullable String userIdMask) {
        this.userIdMask = userIdMask;
    }

    public void setEnabledState(@Nullable Boolean enabledState) {
        this.enabledState = enabledState;
    }

    /** User property to sort by, or null for the controller's default order. */
    @Nullable
    public String getOrderField() {
        return orderField;
    }

    public void setOrderField(@Nullable String orderField) {
        this.orderField = orderField;
    }

    public boolean isAscending() {
        return ascending == null || ascending;
    }

    public void setAscending(boolean ascending) {
        this.ascending = ascending;
    }

    @Override
    public String toString() {
        return "SMUserFilter{" +
            "enabledState=" + enabledState +
            ", userIdMask='" + userIdMask + '\'' +
            ", authRoles=" + authRoles +
            ", includeLinkedProviders=" + includeLinkedProviders +
            ", orderField=" + orderField +
            ", ascending=" + ascending +
            ", page=" + page +
            '}';
    }
}
