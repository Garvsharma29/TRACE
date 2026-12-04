package com.versionx.service;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class BranchInitializationRunner implements ApplicationRunner {

    private final BranchService branchService;

    public BranchInitializationRunner(BranchService branchService) {
        this.branchService = branchService;
    }

    @Override
    public void run(ApplicationArguments args) {
        branchService.ensureDefaultsForExistingProjects();
    }
}
