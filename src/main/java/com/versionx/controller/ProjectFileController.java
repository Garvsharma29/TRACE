package com.versionx.controller;

import com.versionx.dto.ProjectFileContentResponse;
import com.versionx.dto.ProjectFileRequest;
import com.versionx.dto.ProjectFileResponse;
import com.versionx.service.WorkspaceService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/projects/{projectId}/files")
public class ProjectFileController {

    private final WorkspaceService workspaceService;

    public ProjectFileController(WorkspaceService workspaceService) {
        this.workspaceService = workspaceService;
    }

    @PostMapping
    public ResponseEntity<ProjectFileResponse> create(
            @PathVariable Long projectId,
            @Valid @RequestBody ProjectFileRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(workspaceService.create(projectId, request));
    }

    @GetMapping
    public List<ProjectFileResponse> list(@PathVariable Long projectId) {
        return workspaceService.list(projectId);
    }

    @GetMapping("/content")
    public ProjectFileContentResponse read(
            @PathVariable Long projectId,
            @RequestParam String path
    ) {
        return workspaceService.read(projectId, path);
    }

    @PutMapping
    public ProjectFileResponse update(
            @PathVariable Long projectId,
            @Valid @RequestBody ProjectFileRequest request
    ) {
        return workspaceService.update(projectId, request.path(), request);
    }

    @DeleteMapping
    public ResponseEntity<Void> delete(
            @PathVariable Long projectId,
            @RequestParam String path
    ) {
        workspaceService.delete(projectId, path);
        return ResponseEntity.noContent().build();
    }
}
