package com.versionx.exception;

public class BranchNotFoundException extends RuntimeException {

    public BranchNotFoundException(String branchId) {
        super("Branch " + branchId + " was not found");
    }
}
