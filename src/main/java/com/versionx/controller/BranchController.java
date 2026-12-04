package com.versionx.controller;

import com.versionx.dto.BranchCheckoutResponse;
import com.versionx.dto.BranchRequest;
import com.versionx.dto.BranchResponse;
import com.versionx.dto.ConflictResolutionRequest;
import com.versionx.dto.MergeRequest;
import com.versionx.dto.MergeResultResponse;
import com.versionx.dto.PendingMergeResponse;
import com.versionx.service.BranchService;
import com.versionx.service.MergeService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/projects/{projectId}/branches")
public class BranchController {

    private final BranchService branchService;
    private final MergeService mergeService;

    public BranchController(BranchService branchService, MergeService mergeService) {
        this.branchService = branchService;
        this.mergeService = mergeService;
    }

    @PostMapping
    public ResponseEntity<BranchResponse> create(
            @PathVariable Long projectId,
            @Valid @RequestBody BranchRequest request
    ) {
        BranchResponse branch = branchService.create(projectId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{branchId}")
                .buildAndExpand(branch.branchId())
                .toUri();
        return ResponseEntity.created(location).body(branch);
    }

    @GetMapping
    public List<BranchResponse> list(@PathVariable Long projectId) {
        return branchService.list(projectId);
    }

    @GetMapping("/{branchId}")
    public BranchResponse get(@PathVariable Long projectId, @PathVariable String branchId) {
        return branchService.get(projectId, branchId);
    }

    @DeleteMapping("/{branchId}")
    public ResponseEntity<Void> delete(@PathVariable Long projectId, @PathVariable String branchId) {
        branchService.delete(projectId, branchId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{branchId}/checkout")
    public BranchCheckoutResponse checkout(@PathVariable Long projectId, @PathVariable String branchId) {
        return branchService.checkout(projectId, branchId);
    }

    @PostMapping("/{targetBranchId}/merge")
    public MergeResultResponse merge(
            @PathVariable Long projectId,
            @PathVariable String targetBranchId,
            @Valid @RequestBody MergeRequest request
    ) {
        return mergeService.merge(projectId, targetBranchId, request);
    }

    @GetMapping("/{branchId}/conflicts")
    public PendingMergeResponse conflicts(@PathVariable Long projectId, @PathVariable String branchId) {
        return mergeService.conflicts(projectId, branchId);
    }

    @PostMapping("/{branchId}/resolve-conflict")
    public MergeResultResponse resolveConflict(
            @PathVariable Long projectId,
            @PathVariable String branchId,
            @Valid @RequestBody ConflictResolutionRequest request
    ) {
        return mergeService.resolveConflict(projectId, branchId, request);
    }
}
