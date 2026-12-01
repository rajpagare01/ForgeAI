package com.forgeai.sourcecontrol.domain.model;

public enum RepositorySyncStatus {
    PENDING,
    SYNCED,
    SYNCING,
    STALE,
    FAILED,
    INACCESSIBLE,
    DISCONNECTED
}
