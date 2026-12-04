package com.versionx.controller;

import com.versionx.dto.CommitComparisonResponse;
import com.versionx.dto.CommitDetailResponse;
import com.versionx.dto.CommitGraphResponse;
import com.versionx.dto.CommitRequest;
import com.versionx.dto.CommitSummaryResponse;
import com.versionx.dto.RestoreResponse;
import com.versionx.service.CommitService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/projects/{projectId}/commits")
public class CommitController {

    private final CommitService commitService;

    public CommitController(CommitService commitService) {
        this.commitService = commitService;
    }

    @PostMapping
    public ResponseEntity<CommitDetailResponse> create(
            @PathVariable Long projectId,
            @Valid @RequestBody CommitRequest request
    ) {
        CommitDetailResponse created = commitService.create(projectId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{commitId}")
                .buildAndExpand(created.commitId())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @GetMapping
    public List<CommitSummaryResponse> history(@PathVariable Long projectId) {
        return commitService.history(projectId);
    }

    @GetMapping("/graph")
    public CommitGraphResponse graph(@PathVariable Long projectId) {
        return commitService.graph(projectId);
    }

    @GetMapping("/compare")
    public CommitComparisonResponse compare(
            @PathVariable Long projectId,
            @RequestParam String from,
            @RequestParam String to
    ) {
        return commitService.compare(projectId, from, to);
    }

    @GetMapping("/{commitId}")
    public CommitDetailResponse detail(
            @PathVariable Long projectId,
            @PathVariable String commitId
    ) {
        return commitService.detail(projectId, commitId);
    }

    @PostMapping("/{commitId}/restore")
    public RestoreResponse restore(
            @PathVariable Long projectId,
            @PathVariable String commitId
    ) {
        return commitService.restore(projectId, commitId);
    }
}
