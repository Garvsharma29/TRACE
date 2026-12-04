package com.versionx.service;

import org.springframework.stereotype.Component;

import java.util.function.Supplier;

@Component
public class ProjectOperationLock {

    private final Object[] locks = createLocks();

    public <T> T execute(Long projectId, Supplier<T> operation) {
        int lockIndex = Math.floorMod(projectId.hashCode(), locks.length);
        Object lock = locks[lockIndex];
        synchronized (lock) {
            return operation.get();
        }
    }

    private Object[] createLocks() {
        Object[] projectLocks = new Object[64];
        for (int index = 0; index < projectLocks.length; index++) {
            projectLocks[index] = new Object();
        }
        return projectLocks;
    }
}
