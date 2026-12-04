package com.versionx.exception;

public class UnrelatedHistoryException extends RuntimeException {

    public UnrelatedHistoryException() {
        super("Branches have unrelated commit histories and cannot be merged automatically");
    }
}
