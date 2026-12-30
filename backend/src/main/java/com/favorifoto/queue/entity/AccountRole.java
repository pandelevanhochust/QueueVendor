package com.favorifoto.queue.entity;

public enum AccountRole {
    OWNER_ADMIN,
    CO_ADMIN,
    STAFF,
    PLATFORM_ADMIN;

    public boolean isAdmin() {
        return this == OWNER_ADMIN || this == CO_ADMIN;
    }

    public boolean isOwnerAdmin() {
        return this == OWNER_ADMIN;
    }

    public boolean isPlatformAdmin() {
        return this == PLATFORM_ADMIN;
    }
}
