package com.favorifoto.queue.entity;

import java.util.EnumSet;
import java.util.Set;

/**
 * Glossary Session Status lifecycle values.
 */
public enum SessionStatus {
    WAITING,
    ON_AIR,
    REMIND,
    DONE,
    CANCELED,
    NO_SHOW;

    public static final Set<SessionStatus> ACTIVE_STATUSES = EnumSet.of(WAITING, ON_AIR, REMIND);

    public boolean isActive() {
        return ACTIVE_STATUSES.contains(this);
    }
}
