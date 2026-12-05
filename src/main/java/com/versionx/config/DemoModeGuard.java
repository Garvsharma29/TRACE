package com.versionx.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DemoModeGuard implements ApplicationRunner {

    private final boolean demoMode;
    private final String databaseUrl;
    private final Path workspaceRoot;
    private final Path snapshotRoot;

    public DemoModeGuard(
            @Value("${trace.demo-mode:false}") boolean demoMode,
            @Value("${spring.datasource.url}") String databaseUrl,
            @Value("${trace.workspace-root:./workspace/projects}") String workspaceRoot,
            @Value("${trace.snapshot-root:./storage}") String snapshotRoot
    ) {
        this.demoMode = demoMode;
        this.databaseUrl = databaseUrl;
        this.workspaceRoot = Path.of(workspaceRoot).toAbsolutePath().normalize();
        this.snapshotRoot = Path.of(snapshotRoot).toAbsolutePath().normalize();
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!demoMode) return;
        Path temporaryRoot = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize();
        if (!databaseUrl.startsWith("jdbc:h2:mem:")) {
            throw new IllegalStateException("TRACE_DEMO_MODE requires an in-memory H2 database.");
        }
        if (!workspaceRoot.startsWith(temporaryRoot) || !snapshotRoot.startsWith(temporaryRoot)) {
            throw new IllegalStateException("TRACE_DEMO_MODE requires workspace and snapshot roots under the temporary directory.");
        }
    }
}
