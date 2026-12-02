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
import org.jkiss.dbeaver.model.DBPPage;

import java.util.Set;

public class SMUserFilter {
    public enum OrderField {
        USER_ID,
        AUTH_ROLE,
        ENABLED,
        LAST_LOGIN
    }

    @Nullable
    private String userIdMask;
    @Nullable
    private Boolean enabledState;
    @Nullable
    private Set<String> authRoles;
    @Nullable
    private String teamId;
    @Nullable
    private String authProviderId;
    private boolean includeLinkedProviders;
    @Nullable
    private OrderField orderField = OrderField.USER_ID;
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

    @Nullable
    public String getTeamId() {
        return teamId;
    }

    public void setTeamId(@Nullable String teamId) {
        this.teamId = teamId;
    }

    @Nullable
    public String getAuthProviderId() {
        return authProviderId;
    }

    public void setAuthProviderId(@Nullable String authProviderId) {
        this.authProviderId = authProviderId;
    }

    public boolean isIncludeLinkedProviders() {
        return includeLinkedProviders;
    }

    public void setIncludeLinkedProviders(boolean includeLinkedProviders) {
        this.includeLinkedProviders = includeLinkedProviders;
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

    @NotNull
    public OrderField getOrderField() {
        return orderField == null ? OrderField.USER_ID : orderField;
    }

    public void setOrderField(@NotNull OrderField orderField) {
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
            ", teamId='" + teamId + '\'' +
            ", authProviderId='" + authProviderId + '\'' +
            ", includeLinkedProviders=" + includeLinkedProviders +
            ", orderField=" + orderField +
            ", ascending=" + ascending +
            ", page=" + page +
            '}';
    }
}
