package com.aimeeting.platform.security.context;

import com.aimeeting.platform.security.model.UserRoles;

public record CurrentRequestUser(
        Long userId,
        String username,
        String role
) {

    public boolean isSales() {
        return UserRoles.SALES.equals(role);
    }

    public boolean isManager() {
        return UserRoles.MANAGER.equals(role);
    }

    public boolean isAdmin() {
        return UserRoles.ADMIN.equals(role);
    }

    public boolean isManagerOrAdmin() {
        return isManager() || isAdmin();
    }
}
