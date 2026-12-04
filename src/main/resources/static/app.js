const state = {
    projects: [],
    project: null,
    files: [],
    commits: [],
    graph: null,
    graphSelection: null,
    graphZoom: 1,
    branches: [],
    pendingMerge: null,
    currentFile: null,
    originalContent: "",
    busy: new Set(),
    toastTimer: null
};

const elements = {
    projectList: document.querySelector("#project-list"),
    dashboard: document.querySelector("#dashboard"),
    emptyProjectState: document.querySelector("#empty-project-state"),
    globalNotice: document.querySelector("#global-notice"),
    breadcrumbProject: document.querySelector("#breadcrumb-project"),
    projectName: document.querySelector("#project-name"),
    projectDescription: document.querySelector("#project-description"),
    projectAvatar: document.querySelector("#project-avatar"),
    userAvatar: document.querySelector("#user-avatar"),
    projectCreatedAt: document.querySelector("#project-created-at"),
    footerProjectId: document.querySelector("#footer-project-id"),
    healthIndicator: document.querySelector("#health-indicator"),
    healthLabel: document.querySelector("#health-label"),
    statCommits: document.querySelector("#stat-commits"),
    statFiles: document.querySelector("#stat-files"),
    statLatest: document.querySelector("#stat-latest"),
    statLatestDate: document.querySelector("#stat-latest-date"),
    fileList: document.querySelector("#file-list"),
    fileCount: document.querySelector("#file-count"),
    editorPath: document.querySelector("#editor-path"),
    editorState: document.querySelector("#editor-state"),
    codeEditor: document.querySelector("#code-editor"),
    lineNumbers: document.querySelector("#line-numbers"),
    saveFileButton: document.querySelector("#save-file-button"),
    deleteFileButton: document.querySelector("#delete-file-button"),
    newFileButton: document.querySelector("#new-file-button"),
    commitMessage: document.querySelector("#commit-message"),
    commitAuthor: document.querySelector("#commit-author"),
    commitButton: document.querySelector("#commit-button"),
    commitFeedback: document.querySelector("#commit-feedback"),
    branchSelector: document.querySelector("#branch-selector"),
    checkoutBranchButton: document.querySelector("#checkout-branch-button"),
    deleteBranchButton: document.querySelector("#delete-branch-button"),
    createBranchForm: document.querySelector("#create-branch-form"),
    newBranchName: document.querySelector("#new-branch-name"),
    createBranchButton: document.querySelector("#create-branch-button"),
    branchHeadLabel: document.querySelector("#branch-head-label"),
    branchFeedback: document.querySelector("#branch-feedback"),
    mergeBranchForm: document.querySelector("#merge-branch-form"),
    mergeSourceBranch: document.querySelector("#merge-source-branch"),
    mergeMessage: document.querySelector("#merge-message"),
    mergeBranchButton: document.querySelector("#merge-branch-button"),
    pendingMergePanel: document.querySelector("#pending-merge-panel"),
    pendingConflictCount: document.querySelector("#pending-conflict-count"),
    pendingConflicts: document.querySelector("#pending-conflicts"),
    recentCommits: document.querySelector("#recent-commits"),
    recentCount: document.querySelector("#recent-count"),
    historyList: document.querySelector("#history-list"),
    graphBranches: document.querySelector("#graph-branches"),
    graphScroll: document.querySelector("#graph-scroll"),
    graphCanvas: document.querySelector("#graph-canvas"),
    graphEdges: document.querySelector("#graph-edges"),
    graphRows: document.querySelector("#graph-rows"),
    graphDetails: document.querySelector("#graph-details"),
    graphStatus: document.querySelector("#graph-status"),
    compareFrom: document.querySelector("#compare-from"),
    compareTo: document.querySelector("#compare-to"),
    compareButton: document.querySelector("#compare-button"),
    diffPanel: document.querySelector("#diff-panel"),
    diffTitle: document.querySelector("#diff-title"),
    diffSummary: document.querySelector("#diff-summary"),
    diffFiles: document.querySelector("#diff-files"),
    toast: document.querySelector("#toast"),
    projectDialog: document.querySelector("#project-dialog"),
    projectForm: document.querySelector("#project-form"),
    projectFormError: document.querySelector("#project-form-error"),
    createProjectSubmit: document.querySelector("#create-project-submit"),
    fileDialog: document.querySelector("#file-dialog"),
    fileForm: document.querySelector("#file-form"),
    fileFormError: document.querySelector("#file-form-error"),
    createFileSubmit: document.querySelector("#create-file-submit"),
    deleteProjectButton: document.querySelector("#delete-project-button")
};

async function apiRequest(path, options = {}) {
    let response;
    try {
        response = await fetch(path, {
            ...options,
            headers: {
                ...(options.body ? { "Content-Type": "application/json" } : {}),
                ...options.headers
            }
        });
    } catch (error) {
        throw new Error("Cannot reach Trace. Check that the Spring Boot application is running.");
    }

    if (!response.ok) {
        let message = `Request failed with status ${response.status}`;
        try {
            const body = await response.json();
            if (body.message) message = body.message;
        } catch {
            // The server may return a non-JSON error page; keep the HTTP status visible.
        }
        throw new Error(message);
    }

    if (response.status === 204) return null;
    const text = await response.text();
    return text ? JSON.parse(text) : null;
}

function element(tagName, className, text) {
    const node = document.createElement(tagName);
    if (className) node.className = className;
    if (text !== undefined) node.textContent = text;
    return node;
}

function setBusy(key, busy, button, busyLabel) {
    if (busy) state.busy.add(key);
    else state.busy.delete(key);
    if (button) {
        if (busy && !button.dataset.originalLabel) {
            button.dataset.originalLabel = button.textContent.trim();
        }
        button.disabled = busy;
        if (busyLabel) button.textContent = busyLabel;
        else if (!busy && button.dataset.originalLabel) {
            button.textContent = button.dataset.originalLabel;
            delete button.dataset.originalLabel;
        }
    }
}

function showToast(message, type = "success") {
    window.clearTimeout(state.toastTimer);
    elements.toast.textContent = message;
    elements.toast.classList.toggle("is-error", type === "error");
    elements.toast.classList.add("is-visible");
    state.toastTimer = window.setTimeout(() => elements.toast.classList.remove("is-visible"), 3600);
}

function showGlobalError(message) {
    elements.globalNotice.textContent = message;
    elements.globalNotice.hidden = !message;
}

function setApiStatus(online, message) {
    elements.healthIndicator.classList.toggle("is-online", online);
    elements.healthIndicator.classList.toggle("is-offline", !online);
    elements.healthIndicator.classList.remove("is-pending");
    elements.healthLabel.textContent = message;
}

function formatDate(value, options = { dateStyle: "medium", timeStyle: "short" }) {
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) return "Unknown date";
    return new Intl.DateTimeFormat(undefined, options).format(date);
}

function relativeDate(value) {
    const timestamp = new Date(value).getTime();
    if (Number.isNaN(timestamp)) return "Unknown time";
    const seconds = Math.max(0, Math.floor((Date.now() - timestamp) / 1000));
    if (seconds < 60) return "just now";
    if (seconds < 3600) return `${Math.floor(seconds / 60)}m ago`;
    if (seconds < 86400) return `${Math.floor(seconds / 3600)}h ago`;
    if (seconds < 604800) return `${Math.floor(seconds / 86400)}d ago`;
    return formatDate(value, { dateStyle: "medium" });
}

function shortId(value, length = 8) {
    return value ? value.slice(0, length) : "—";
}

function renderProjectList() {
    elements.projectList.replaceChildren();
    if (state.projects.length === 0) {
        elements.projectList.append(element("p", "sidebar-loading", "No projects yet"));
        return;
    }

    for (const project of state.projects) {
        const button = element("button", "project-nav-item");
        button.type = "button";
        button.classList.toggle("is-active", state.project?.id === project.id);
        button.setAttribute("aria-current", state.project?.id === project.id ? "page" : "false");

        const icon = element("span", "project-nav-icon", project.name.trim().charAt(0).toUpperCase() || "P");
        icon.setAttribute("aria-hidden", "true");
        const name = element("span", "project-nav-name", project.name);
        name.title = project.name;
        const count = element("span", "project-nav-count", String(project.id));
        button.append(icon, name, count);
        button.addEventListener("click", () => selectProject(project));
        elements.projectList.append(button);
    }
}

function renderProjectHeader() {
    const project = state.project;
    const name = project.name || "Untitled project";
    elements.breadcrumbProject.textContent = name;
    elements.projectName.textContent = name;
    elements.projectAvatar.textContent = name.trim().charAt(0).toUpperCase() || "P";
    elements.userAvatar.textContent = name.trim().charAt(0).toUpperCase() || "P";
    elements.projectDescription.textContent = project.description || "A local Trace workspace.";
    elements.projectCreatedAt.textContent = `Created ${formatDate(project.createdAt, { dateStyle: "medium" })}`;
    elements.footerProjectId.textContent = `Project ${project.id}`;
}

function renderFiles() {
    elements.fileList.replaceChildren();
    elements.fileCount.textContent = String(state.files.length);
    elements.statFiles.textContent = String(state.files.length);
    if (state.files.length === 0) {
        elements.fileList.append(element("div", "file-tree-empty", "No files yet. Create a file to begin."));
        return;
    }

    for (const file of state.files) {
        const row = element("button", "file-row");
        row.type = "button";
        row.classList.toggle("is-selected", state.currentFile === file.path);
        row.setAttribute("aria-label", `Open ${file.path}`);
        const icon = element("span", "file-row-icon", "{ }");
        icon.setAttribute("aria-hidden", "true");
        const path = element("span", "file-row-name", file.path);
        path.title = file.path;
        const size = element("span", "file-row-size", formatBytes(file.size));
        row.append(icon, path, size);
        row.addEventListener("click", () => openFile(file.path));
        elements.fileList.append(row);
    }
}

function formatBytes(bytes) {
    if (!Number.isFinite(bytes) || bytes < 0) return "";
    if (bytes < 1024) return `${bytes} B`;
    if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
    return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function updateEditorState() {
    const hasFile = Boolean(state.currentFile);
    const dirty = hasFile && elements.codeEditor.value !== state.originalContent;
    elements.editorState.classList.toggle("is-dirty", dirty);
    elements.editorState.textContent = !hasFile
        ? "Choose a file to view or edit"
        : dirty ? "● Unsaved changes" : "All changes saved";
    elements.saveFileButton.disabled = !hasFile || !dirty || state.busy.has("save-file")
        || Boolean(state.pendingMerge?.pending);
    elements.deleteFileButton.disabled = !hasFile || state.busy.has("delete-file")
        || Boolean(state.pendingMerge?.pending);
    elements.codeEditor.disabled = !hasFile || Boolean(state.pendingMerge?.pending);
    updateLineNumbers();
}

function updateLineNumbers() {
    const lineCount = Math.max(1, elements.codeEditor.value.split("\n").length);
    elements.lineNumbers.textContent = Array.from({ length: Math.min(lineCount, 2000) }, (_, index) => index + 1)
        .join("\n");
}

function clearEditor() {
    state.currentFile = null;
    state.originalContent = "";
    elements.editorPath.textContent = "No file selected";
    elements.editorPath.removeAttribute("title");
    elements.codeEditor.value = "";
    elements.codeEditor.disabled = true;
    elements.saveFileButton.disabled = true;
    elements.deleteFileButton.disabled = true;
    updateEditorState();
    renderFiles();
}

async function openFile(path) {
    if (state.currentFile && elements.codeEditor.value !== state.originalContent) {
        const leave = window.confirm("Discard your unsaved changes and open another file?");
        if (!leave) return;
    }
    const projectId = state.project?.id;
    if (!projectId) return;

    elements.editorState.textContent = "Loading file…";
    try {
        const query = new URLSearchParams({ path });
        const file = await apiRequest(`/api/projects/${projectId}/files/content?${query}`);
        if (state.project?.id !== projectId) return;
        state.currentFile = file.path;
        state.originalContent = file.content;
        elements.editorPath.textContent = file.path;
        elements.editorPath.title = file.path;
        elements.codeEditor.value = file.content;
        updateEditorState();
        renderFiles();
        elements.codeEditor.focus();
    } catch (error) {
        elements.editorState.textContent = "Could not load file";
        showToast(error.message, "error");
    }
}

function renderRecentCommits() {
    elements.recentCommits.replaceChildren();
    const recent = state.commits.slice(0, 4);
    elements.recentCount.textContent = String(state.commits.length);
    if (recent.length === 0) {
        elements.recentCommits.append(element("p", "recent-empty", "Your commit activity will appear here."));
        return;
    }

    for (const commit of recent) {
        const item = element("div", "recent-item");
        const dot = element("span", "timeline-dot");
        dot.setAttribute("aria-hidden", "true");
        const body = element("div", "recent-body");
        const message = element("div", "recent-message", commit.message);
        message.title = commit.message;
        const meta = element("div", "recent-meta");
        const id = element("span", "recent-hash", shortId(commit.commitId));
        id.title = commit.commitId;
        const date = element("span", "", relativeDate(commit.createdAt));
        meta.append(id, date);
        body.append(message, meta);
        item.append(dot, body);
        elements.recentCommits.append(item);
    }
}

function renderCommitSelects() {
    const previousFrom = elements.compareFrom.value;
    const previousTo = elements.compareTo.value;
    const options = [new Option("Select commit", "")];
    for (const commit of state.commits) {
        const label = `${shortId(commit.commitId)} · ${commit.message}`;
        options.push(new Option(label, commit.commitId));
    }
    elements.compareFrom.replaceChildren(...options.map((option) => option.cloneNode(true)));
    elements.compareTo.replaceChildren(...options.map((option) => option.cloneNode(true)));

    const ids = new Set(state.commits.map((commit) => commit.commitId));
    if (ids.has(previousFrom)) elements.compareFrom.value = previousFrom;
    if (ids.has(previousTo)) elements.compareTo.value = previousTo;
    if (state.commits.length >= 2 && !elements.compareFrom.value && !elements.compareTo.value) {
        elements.compareFrom.value = state.commits[state.commits.length - 1].commitId;
        elements.compareTo.value = state.commits[0].commitId;
    }
    elements.compareFrom.disabled = state.commits.length === 0;
    elements.compareTo.disabled = state.commits.length === 0;
    updateCompareButton();
}

function updateCompareButton() {
    elements.compareButton.disabled = !elements.compareFrom.value
        || !elements.compareTo.value
        || state.busy.has("compare");
}

function renderHistory() {
    elements.historyList.replaceChildren();
    if (state.commits.length === 0) {
        elements.historyList.append(element("div", "history-empty", "No commits yet. Save a checkpoint to start your history."));
        return;
    }

    for (const commit of state.commits) {
        const row = element("article", "history-row");
        const messageWrap = element("div", "history-message-wrap");
        const dot = element("span", "history-commit-dot");
        dot.setAttribute("aria-hidden", "true");
        const messageBlock = element("div", "history-message-block");
        const message = element("div", "history-message", commit.message);
        message.title = commit.message;
        const date = element("div", "history-date", formatDate(commit.createdAt));
        messageBlock.append(message, date);
        messageWrap.append(dot, messageBlock);

        const identifiers = element("div", "history-identifiers");
        const commitId = element("div", "history-hash", `ID  ${commit.commitId}`);
        commitId.title = `Commit ID: ${commit.commitId}`;
        const snapshotHash = element("div", "history-snapshot-hash", `SHA ${commit.snapshotHash}`);
        snapshotHash.title = `Snapshot SHA-256: ${commit.snapshotHash}`;
        identifiers.append(commitId, snapshotHash);
        const parents = [commit.firstParentCommitId, commit.secondParentCommitId].filter(Boolean);
        if (parents.length > 0) {
            const parentLabel = element("div", "history-parents", `${parents.length === 2 ? "Merge parents" : "Parent"}  ${parents.map(shortId).join(" · ")}`);
            parentLabel.title = parents.join("\n");
            identifiers.append(parentLabel);
        }
        const count = element("div", "history-file-count", `${commit.fileCount} files`);
        const actions = element("div", "history-actions");
        const restore = element("button", "history-action restore-action", "Restore");
        restore.type = "button";
        restore.setAttribute("aria-label", `Restore commit ${shortId(commit.commitId)}`);
        restore.addEventListener("click", () => restoreCommit(commit));
        actions.append(restore);
        row.append(messageWrap, identifiers, count, actions);
        elements.historyList.append(row);
    }
}

const GRAPH_COLORS = ["#a78bfa", "#60a5fa", "#4ade80", "#fbbf24", "#fb7185", "#2dd4bf", "#c084fc"];

function graphLaneLayout(graph) {
    const branches = [...(graph.branches || [])].sort((first, second) => {
        if (first.active !== second.active) return first.active ? -1 : 1;
        if (first.defaultBranch !== second.defaultBranch) return first.defaultBranch ? -1 : 1;
        return first.name.localeCompare(second.name);
    });
    const commitById = new Map((graph.commits || []).map((commit) => [commit.commitId, commit]));
    const laneByBranch = new Map();
    const laneByCommit = new Map();

    branches.forEach((branch, lane) => {
        laneByBranch.set(branch.branchId, lane);
        const visited = new Set();
        const pending = branch.headCommitId ? [branch.headCommitId] : [];
        while (pending.length > 0) {
            const commitId = pending.pop();
            if (!commitId || visited.has(commitId)) continue;
            visited.add(commitId);
            const commit = commitById.get(commitId);
            if (!commit) continue;
            if (!laneByCommit.has(commitId)) laneByCommit.set(commitId, lane);
            if (commit.firstParentCommitId) pending.push(commit.firstParentCommitId);
            if (commit.secondParentCommitId) pending.push(commit.secondParentCommitId);
        }
    });

    for (const commit of graph.commits || []) {
        if (!laneByCommit.has(commit.commitId)) laneByCommit.set(commit.commitId, 0);
    }

    return { branches, laneByBranch, laneByCommit, commitById, laneCount: Math.max(branches.length, 1) };
}

function renderGraph() {
    const graph = state.graph;
    elements.graphBranches.replaceChildren();
    elements.graphRows.replaceChildren();
    elements.graphEdges.replaceChildren();

    if (!graph) {
        elements.graphRows.append(element("div", "graph-empty", "No commit graph data is available."));
        return;
    }

    const layout = graphLaneLayout(graph);
    for (const branch of layout.branches) {
        const lane = layout.laneByBranch.get(branch.branchId) || 0;
        const reference = element("button", `graph-ref${branch.active ? " is-active" : ""}`);
        reference.type = "button";
        reference.style.setProperty("--ref-color", GRAPH_COLORS[lane % GRAPH_COLORS.length]);
        reference.disabled = branch.active || state.busy.has("checkout-branch");
        reference.setAttribute("aria-label", branch.active
            ? `${branch.name}, current branch`
            : `Check out branch ${branch.name}`);
        reference.append(
            element("span", "", branch.name),
            element("span", "graph-ref-head", branch.headCommitId ? `HEAD ${shortId(branch.headCommitId)}` : "unborn"),
            branch.active ? element("span", "graph-ref-head", "CURRENT") : element("span", "graph-ref-head", "CHECKOUT")
        );
        reference.addEventListener("click", async () => {
            elements.branchSelector.value = branch.branchId;
            await checkoutBranch();
        });
        elements.graphBranches.append(reference);
    }

    const commits = graph.commits || [];
    if (commits.length === 0) {
        elements.graphRows.append(element("div", "graph-empty", "No commits yet. Create a commit to start the graph."));
        elements.graphDetails.replaceChildren(element(
            "div", "graph-details-empty", "Commit details will appear here after the first commit."
        ));
        return;
    }

    if (state.graphSelection && !layout.commitById.has(state.graphSelection.commit.commitId)) {
        state.graphSelection = null;
    }

    const zoom = state.graphZoom;
    const rowHeight = 68 * zoom;
    const laneSpacing = 52 * zoom;
    const laneWidth = Math.max(72 * zoom, (layout.laneCount - 1) * laneSpacing + 42 * zoom);
    elements.graphCanvas.style.setProperty("--graph-lane-width", `${laneWidth}px`);
    elements.graphCanvas.style.setProperty("--graph-row-height", `${rowHeight}px`);
    elements.graphCanvas.style.minWidth = `${laneWidth + 300}px`;
    elements.graphEdges.setAttribute("width", String(laneWidth));
    elements.graphEdges.setAttribute("height", String(rowHeight * commits.length));
    elements.graphEdges.setAttribute("viewBox", `0 0 ${laneWidth} ${rowHeight * commits.length}`);

    const rowIndexById = new Map(commits.map((commit, index) => [commit.commitId, index]));
    const refsByHead = new Map();
    for (const branch of layout.branches) {
        if (!branch.headCommitId) continue;
        if (!refsByHead.has(branch.headCommitId)) refsByHead.set(branch.headCommitId, []);
        refsByHead.get(branch.headCommitId).push(branch);
    }

    commits.forEach((commit, rowIndex) => {
        const lane = layout.laneByCommit.get(commit.commitId) || 0;
        const color = GRAPH_COLORS[lane % GRAPH_COLORS.length];
        const nodeX = lane * laneSpacing + 21 * zoom;
        const nodeY = rowIndex * rowHeight + rowHeight / 2;
        const row = element("article", "graph-row");
        row.id = `graph-row-${commit.commitId}`;
        row.dataset.commitId = commit.commitId;

        const laneCell = element("div", "graph-lane-cell");
        const node = element("button", `graph-node${commit.secondParentCommitId ? " is-merge" : ""}`
            + `${state.graphSelection?.commit.commitId === commit.commitId ? " is-selected" : ""}`);
        node.type = "button";
        node.style.left = `${nodeX}px`;
        node.style.setProperty("--node-color", color);
        node.setAttribute("aria-label", `Inspect ${commit.secondParentCommitId ? "merge " : ""}commit ${commit.message}`);
        node.title = `Commit ${commit.commitId}`;
        node.append(element("span", "graph-node-marker"));
        node.addEventListener("click", () => openGraphCommit(commit.commitId));
        laneCell.append(node);

        const content = element("div", "graph-commit-content");
        const topLine = element("div", "graph-commit-topline");
        const message = element("button", "graph-message-button", commit.message);
        message.type = "button";
        message.title = commit.message;
        message.addEventListener("click", () => openGraphCommit(commit.commitId));
        topLine.append(message);
        if (commit.secondParentCommitId) {
            topLine.append(element("span", "graph-merge-label", "MERGE"));
        }
        for (const branch of refsByHead.get(commit.commitId) || []) {
            const ref = element("span", "graph-ref-label", branch.name);
            const branchLane = layout.laneByBranch.get(branch.branchId) || 0;
            ref.style.setProperty("--ref-color", GRAPH_COLORS[branchLane % GRAPH_COLORS.length]);
            topLine.append(ref);
        }

        const meta = element("div", "graph-commit-meta");
        const commitId = element("span", "graph-commit-id", shortId(commit.commitId));
        commitId.title = `Commit ID: ${commit.commitId}`;
        const author = element("span", "graph-commit-author", commit.author || "Not recorded");
        const date = element("span", "", formatDate(commit.createdAt));
        meta.append(commitId, author, date);
        content.append(topLine, meta);

        const parents = [
            [commit.firstParentCommitId, "parent"],
            [commit.secondParentCommitId, "merge parent"]
        ].filter(([parentId]) => parentId);
        if (parents.length > 0) {
            const parentLinks = element("div", "graph-commit-meta");
            for (const [parentId, label] of parents) {
                const link = element("button", "graph-parent-link", `${label} ${shortId(parentId)}`);
                link.type = "button";
                link.title = `Navigate to ${label} ${parentId}`;
                link.addEventListener("click", () => navigateToGraphCommit(parentId));
                parentLinks.append(link);
            }
            content.append(parentLinks);
        }
        row.append(laneCell, content);
        elements.graphRows.append(row);

        for (const [parentId, parentIndex] of [
            [commit.firstParentCommitId, 0],
            [commit.secondParentCommitId, 1]
        ]) {
            const targetRow = rowIndexById.get(parentId);
            if (targetRow === undefined) continue;
            const parentLane = layout.laneByCommit.get(parentId) || 0;
            const parentX = parentLane * laneSpacing + 21 * zoom;
            const parentY = targetRow * rowHeight + rowHeight / 2;
            const path = document.createElementNS("http://www.w3.org/2000/svg", "path");
            const controlY = (nodeY + parentY) / 2;
            path.setAttribute("d", `M ${nodeX} ${nodeY} C ${nodeX} ${controlY}, ${parentX} ${controlY}, ${parentX} ${parentY}`);
            path.setAttribute("stroke", color);
            if (parentIndex === 1) path.classList.add("is-second-parent");
            elements.graphEdges.append(path);
        }
    });
    renderGraphDetails();
}

async function openGraphCommit(commitId) {
    if (!state.project || state.busy.has("graph-detail")) return;
    const projectId = state.project.id;
    const commit = (state.graph?.commits || []).find((item) => item.commitId === commitId);
    if (!commit) return;
    state.graphSelection = { commit, loading: true };
    renderGraph();
    elements.graphDetails.replaceChildren(element("div", "graph-loading", "Loading commit details…"));
    state.busy.add("graph-detail");

    try {
        const detail = await apiRequest(
            `/api/projects/${projectId}/commits/${encodeURIComponent(commitId)}`
        );
        let changes;
        if (detail.firstParentCommitId) {
            const query = new URLSearchParams({ from: detail.firstParentCommitId, to: commitId });
            const comparison = await apiRequest(`/api/projects/${projectId}/commits/compare?${query}`);
            changes = comparison.files.filter((file) => file.changeType !== "UNCHANGED");
        } else {
            changes = detail.files.map((file) => ({
                path: file.path,
                changeType: "ADDED",
                fromHash: null,
                toHash: file.contentHash,
                diff: []
            }));
        }
        if (state.project?.id !== projectId || state.graphSelection?.commit.commitId !== commitId) return;
        state.graphSelection = { commit, detail, changes, selectedPath: changes[0]?.path || null };
        renderGraphDetails();
        renderGraph();
    } catch (error) {
        if (state.project?.id !== projectId) return;
        state.graphSelection = { commit, error: error.message };
        renderGraphDetails();
    } finally {
        state.busy.delete("graph-detail");
    }
}

async function navigateToGraphCommit(commitId) {
    await openGraphCommit(commitId);
    const row = document.getElementById(`graph-row-${commitId}`);
    if (row) {
        elements.graphScroll.scrollTo({ top: row.offsetTop, behavior: "smooth" });
    }
}

function renderGraphDetails() {
    const selection = state.graphSelection;
    elements.graphDetails.replaceChildren();
    if (!selection) {
        elements.graphDetails.append(element(
            "div", "graph-details-empty", "Select a commit node to inspect its metadata and changes."
        ));
        return;
    }
    if (selection.loading) {
        elements.graphDetails.append(element("div", "graph-loading", "Loading commit details…"));
        return;
    }
    if (selection.error) {
        elements.graphDetails.append(element("div", "graph-details-empty", `Could not load commit: ${selection.error}`));
        return;
    }

    const { commit, detail, changes } = selection;
    elements.graphDetails.append(
        element("h3", "graph-detail-heading", detail.message),
        element("div", "graph-detail-id", detail.commitId)
    );
    const metadata = element("dl", "graph-detail-meta");
    for (const [label, value] of [
        ["Author", detail.author || "Not recorded"],
        ["Created", formatDate(detail.createdAt)],
        ["Files", String(detail.files.length)],
        ["Commit type", detail.secondParentCommitId ? "Two-parent merge" : "Commit"],
        ["Snapshot SHA-256", detail.snapshotHash]
    ]) {
        const item = element("div", "");
        item.append(element("dt", "", label), element("dd", "", value));
        metadata.append(item);
    }
    elements.graphDetails.append(metadata);

    const parents = [detail.firstParentCommitId, detail.secondParentCommitId].filter(Boolean);
    elements.graphDetails.append(element("h4", "graph-detail-section-title", "Parents"));
    const parentList = element("div", "graph-detail-parents");
    if (parents.length === 0) {
        parentList.append(element("span", "graph-commit-meta", "Root commit"));
    } else {
        for (const [index, parentId] of parents.entries()) {
            const parent = element("button", "graph-parent-link", `${index === 1 ? "Merge parent" : "Parent"} ${shortId(parentId)}`);
            parent.type = "button";
            parent.addEventListener("click", () => navigateToGraphCommit(parentId));
            parentList.append(parent);
        }
    }
    elements.graphDetails.append(parentList, element("h4", "graph-detail-section-title", `Changed files · ${changes.length}`));

    const fileList = element("div", "graph-detail-file-list");
    if (changes.length === 0) {
        fileList.append(element("p", "graph-commit-meta", "No file changes in this snapshot."));
    } else {
        for (const change of changes) {
            const button = element("button", `graph-file-button${selection.selectedPath === change.path ? " is-selected" : ""}`);
            button.type = "button";
            button.title = `${change.changeType}: ${change.path}`;
            button.append(
                element("span", `graph-file-type ${change.changeType.toLowerCase()}`, change.changeType),
                element("span", "", change.path)
            );
            button.addEventListener("click", () => {
                selection.selectedPath = change.path;
                renderGraphDetails();
            });
            fileList.append(button);
        }
    }
    elements.graphDetails.append(fileList);

    const selectedChange = changes.find((change) => change.path === selection.selectedPath);
    if (selectedChange) renderGraphFileDiff(selectedChange);

    const actions = element("div", "graph-detail-actions");
    const restore = element("button", "history-action restore-action", "Restore workspace");
    restore.type = "button";
    restore.addEventListener("click", () => restoreCommit({
        ...commit,
        message: detail.message,
        fileCount: detail.files.length
    }));
    actions.append(restore);
    elements.graphDetails.append(actions);
}

function renderGraphFileDiff(change) {
    const diff = element("div", "graph-file-diff");
    if (change.changeType === "MODIFIED" && change.diff?.length) {
        for (const line of change.diff) {
            const lineClass = line.startsWith("+ ")
                ? "graph-file-diff-line is-added"
                : line.startsWith("- ") ? "graph-file-diff-line is-removed" : "graph-file-diff-line";
            diff.append(element("span", lineClass, line));
        }
    } else if (change.changeType === "MODIFIED") {
        diff.append(element("span", "graph-file-diff-line", "Binary or non-UTF-8 content changed."));
    } else {
        const content = change.changeType === "ADDED" ? "Added in this commit." : "Deleted in this commit.";
        diff.append(element("span", "graph-file-diff-line", content));
    }
    const hashInfo = element("span", "graph-file-diff-line", `Snapshot hash: ${change.toHash || change.fromHash || "not available"}`);
    diff.append(hashInfo);
    elements.graphDetails.append(diff);
}

function updateGraphZoom(delta) {
    state.graphZoom = delta === 0
        ? 1
        : Math.min(1.5, Math.max(0.7, Math.round((state.graphZoom + delta) * 10) / 10));
    document.querySelector("#graph-zoom-reset").textContent = `${Math.round(state.graphZoom * 100)}%`;
    renderGraph();
}

async function checkHealth() {
    try {
        await apiRequest("/api/health");
        setApiStatus(true, "API connected");
    } catch (error) {
        setApiStatus(false, "API offline");
        showGlobalError(error.message);
    }
}

async function loadProjects(preferredProjectId) {
    try {
        const projects = await apiRequest("/api/projects");
        state.projects = Array.isArray(projects) ? projects : [];
        renderProjectList();
        const selected = state.projects.find((project) => project.id === preferredProjectId)
            || state.projects.find((project) => project.id === state.project?.id)
            || state.projects[0];
        if (selected) {
            await selectProject(selected);
        } else {
            state.project = null;
            state.files = [];
            state.commits = [];
            state.graph = null;
            state.graphSelection = null;
            state.currentFile = null;
            state.originalContent = "";
            elements.dashboard.hidden = true;
            elements.emptyProjectState.hidden = false;
            elements.breadcrumbProject.textContent = "Select a project";
            elements.deleteProjectButton.disabled = true;
            elements.newFileButton.disabled = true;
            elements.commitButton.disabled = true;
            elements.statCommits.textContent = "—";
            elements.statFiles.textContent = "—";
            renderProjectList();
        }
        showGlobalError("");
    } catch (error) {
        elements.projectList.replaceChildren(element("p", "sidebar-loading", "Could not load projects"));
        showGlobalError(error.message);
        setApiStatus(false, "API unavailable");
    }
}

async function selectProject(project) {
    if (state.currentFile && elements.codeEditor.value !== state.originalContent
        && state.project?.id !== project.id) {
        if (!window.confirm("Switch projects and discard unsaved file changes?")) return;
    }

    state.project = project;
    state.currentFile = null;
    state.originalContent = "";
    state.files = [];
    state.commits = [];
    elements.dashboard.hidden = false;
    elements.emptyProjectState.hidden = true;
    elements.deleteProjectButton.disabled = false;
    elements.newFileButton.disabled = false;
    renderProjectHeader();
    renderProjectList();
    clearEditor();
    elements.statCommits.textContent = "…";
    elements.statFiles.textContent = "…";
    elements.recentCommits.replaceChildren(element("p", "recent-empty", "Loading activity…"));
    elements.historyList.replaceChildren(element("div", "history-empty", "Loading commit history…"));
    elements.graphRows.replaceChildren(element("div", "graph-loading", "Loading commit graph…"));
    elements.graphBranches.replaceChildren();
    elements.graphStatus.hidden = true;
    state.graph = null;
    state.graphSelection = null;
    elements.graphDetails.replaceChildren(element(
        "div", "graph-details-empty", "Select a commit node to inspect its metadata and changes."
    ));
    elements.diffPanel.hidden = true;
    elements.commitFeedback.hidden = true;
    elements.commitMessage.value = "";

    await Promise.all([loadFiles(), loadCommits(), loadBranches(), loadGraph()]);
}

async function loadFiles() {
    const projectId = state.project?.id;
    if (!projectId) return;
    try {
        const files = await apiRequest(`/api/projects/${projectId}/files`);
        if (state.project?.id !== projectId) return;
        state.files = Array.isArray(files) ? files : [];
        renderFiles();
    } catch (error) {
        if (state.project?.id !== projectId) return;
        state.files = [];
        renderFiles();
        showToast(`Unable to load project files: ${error.message}`, "error");
    }
}

async function loadCommits() {
    const projectId = state.project?.id;
    if (!projectId) return;
    try {
        const commits = await apiRequest(`/api/projects/${projectId}/commits`);
        if (state.project?.id !== projectId) return;
        state.commits = Array.isArray(commits) ? commits : [];
        elements.statCommits.textContent = String(state.commits.length);
        if (state.commits.length > 0) {
            const latest = state.commits[0];
            elements.statLatest.textContent = latest.message;
            elements.statLatest.title = latest.message;
            elements.statLatestDate.textContent = relativeDate(latest.createdAt);
        } else {
            elements.statLatest.textContent = "No commits yet";
            elements.statLatest.title = "";
            elements.statLatestDate.textContent = "Create your first commit";
        }
        renderRecentCommits();
        renderHistory();
        renderCommitSelects();
    } catch (error) {
        if (state.project?.id !== projectId) return;
        elements.statCommits.textContent = "—";
        state.commits = [];
        renderRecentCommits();
        renderHistory();
        renderCommitSelects();
        showToast(`Unable to load commit history: ${error.message}`, "error");
    }
}

async function loadGraph() {
    const projectId = state.project?.id;
    if (!projectId) return;
    try {
        const graph = await apiRequest(`/api/projects/${projectId}/commits/graph`);
        if (state.project?.id !== projectId) return;
        state.graph = graph;
        elements.graphStatus.hidden = true;
        renderGraph();
    } catch (error) {
        if (state.project?.id !== projectId) return;
        state.graph = null;
        elements.graphBranches.replaceChildren();
        elements.graphRows.replaceChildren(element("div", "graph-empty", "Commit graph could not be loaded."));
        elements.graphStatus.textContent = `Unable to load commit graph: ${error.message}`;
        elements.graphStatus.hidden = false;
        elements.graphDetails.replaceChildren(element(
            "div", "graph-details-empty", "Graph details are unavailable until the graph API responds."
        ));
    }
}

function activeBranch() {
    return state.branches.find((branch) => branch.active) || null;
}

function selectedBranch() {
    return state.branches.find((branch) => branch.branchId === elements.branchSelector.value) || null;
}

function renderBranches() {
    const active = activeBranch();
    const previousBranch = elements.branchSelector.value;
    const previousSource = elements.mergeSourceBranch.value;
    const branchOptions = state.branches.map((branch) => {
        const label = `${branch.name}${branch.defaultBranch ? " · default" : ""}${branch.active ? " · current" : ""}`;
        return new Option(label, branch.branchId);
    });
    elements.branchSelector.replaceChildren(...branchOptions.map((option) => option.cloneNode(true)));
    if (state.branches.some((branch) => branch.branchId === previousBranch)) {
        elements.branchSelector.value = previousBranch;
    } else if (active) {
        elements.branchSelector.value = active.branchId;
    }

    const sourceOptions = state.branches
        .filter((branch) => !branch.active)
        .map((branch) => new Option(branch.name, branch.branchId));
    elements.mergeSourceBranch.replaceChildren(new Option("Select source branch", ""), ...sourceOptions);
    if (sourceOptions.some((option) => option.value === previousSource)) {
        elements.mergeSourceBranch.value = previousSource;
    }

    elements.branchHeadLabel.textContent = active
        ? `${active.name} · HEAD ${shortId(active.headCommitId)}`
        : "No branch selected";
    elements.checkoutBranchButton.disabled = !active
        || elements.branchSelector.value === active.branchId
        || state.busy.has("checkout-branch");
    const selected = selectedBranch();
    elements.deleteBranchButton.disabled = !selected || selected.active || selected.defaultBranch
        || state.busy.has("delete-branch");
    elements.branchSelector.disabled = state.branches.length < 2 || state.busy.has("checkout-branch");
    elements.mergeSourceBranch.disabled = sourceOptions.length === 0 || state.busy.has("merge-branches");
    elements.createBranchButton.disabled = Boolean(state.pendingMerge?.pending)
        || state.busy.has("create-branch");
    elements.newBranchName.disabled = Boolean(state.pendingMerge?.pending);
    elements.newFileButton.disabled = Boolean(state.pendingMerge?.pending);
    updateEditorState();
    elements.mergeBranchButton.disabled = !active
        || !elements.mergeSourceBranch.value
        || !elements.mergeMessage.value.trim()
        || Boolean(state.pendingMerge?.pending)
        || state.busy.has("merge-branches");
}

async function loadBranches() {
    const projectId = state.project?.id;
    if (!projectId) return;
    try {
        const branches = await apiRequest(`/api/projects/${projectId}/branches`);
        if (state.project?.id !== projectId) return;
        state.branches = Array.isArray(branches) ? branches : [];
        renderBranches();
        await loadPendingMerge();
    } catch (error) {
        if (state.project?.id !== projectId) return;
        state.branches = [];
        state.pendingMerge = null;
        renderBranches();
        showToast(`Unable to load branches: ${error.message}`, "error");
    }
}

async function loadPendingMerge() {
    const projectId = state.project?.id;
    const active = activeBranch();
    if (!projectId || !active) {
        state.pendingMerge = null;
        renderPendingConflicts();
        return;
    }
    try {
        const pending = await apiRequest(
            `/api/projects/${projectId}/branches/${encodeURIComponent(active.branchId)}/conflicts`
        );
        if (state.project?.id !== projectId || activeBranch()?.branchId !== active.branchId) return;
        state.pendingMerge = pending?.pending ? pending : null;
        renderPendingConflicts();
        renderBranches();
    } catch (error) {
        showToast(`Unable to load merge conflicts: ${error.message}`, "error");
    }
}

function renderPendingConflicts() {
    const pending = state.pendingMerge;
    elements.pendingMergePanel.hidden = !pending?.pending;
    elements.pendingConflicts.replaceChildren();
    if (!pending?.pending) return;
    elements.pendingConflictCount.textContent = String(pending.unresolvedCount);
    for (const conflict of pending.conflicts || []) {
        const card = element("article", "merge-conflict-card");
        const title = element("div", "merge-conflict-title");
        title.append(
            element("span", "", conflict.path),
            element("span", "merge-conflict-type", conflict.resolved
                ? `RESOLVED · ${conflict.resolutionStrategy || "manual"}`
                : conflict.conflictType)
        );
        card.append(title);
        const sides = element("div", "merge-conflict-sides");
        for (const [label, content] of [
            ["Source version", conflict.sourceContent],
            ["Current target", conflict.targetContent]
        ]) {
            const side = element("div", "merge-conflict-side");
            side.append(
                element("strong", "", label),
                element("pre", "", content === null ? "(file deleted)" : content ?? "(file absent)")
            );
            sides.append(side);
        }
        card.append(sides);
        const actions = element("div", "merge-conflict-actions");
        if (conflict.resolved) {
            actions.append(element("span", "merge-conflict-resolved", "Resolution saved"));
        } else {
            for (const [label, strategy] of [["Use source", "SOURCE"], ["Use target", "TARGET"]]) {
                const button = element("button", "button button-secondary button-small", label);
                button.type = "button";
                button.disabled = state.busy.has("resolve-conflict");
                button.addEventListener("click", () => resolveConflict(conflict.path, strategy));
                actions.append(button);
            }
            const content = element("textarea", "");
            content.setAttribute("aria-label", `Manual resolution for ${conflict.path}`);
            content.placeholder = conflict.binary
                ? "Manual input is UTF-8 text; choose source or target for binary content."
                : "Enter the complete resolved file content.";
            content.value = conflict.targetContent ?? conflict.sourceContent ?? "";
            const manual = element("button", "button button-primary button-small", "Save manual resolution");
            manual.type = "button";
            manual.disabled = state.busy.has("resolve-conflict");
            manual.addEventListener("click", () => resolveConflict(conflict.path, "MANUAL", content.value));
            actions.append(content, manual);
        }
        card.append(actions);
        elements.pendingConflicts.append(card);
    }
}

function setBranchFeedback(message, isError = false) {
    elements.branchFeedback.textContent = message;
    elements.branchFeedback.className = `inline-feedback ${isError ? "is-error" : "is-success"}`;
    elements.branchFeedback.hidden = !message;
}

async function createBranch(event) {
    event.preventDefault();
    if (!state.project || state.busy.has("create-branch")) return;
    const projectId = state.project.id;
    const name = elements.newBranchName.value.trim();
    setBranchFeedback("");
    setBusy("create-branch", true, elements.createBranchButton, "Creating…");
    try {
        const branch = await apiRequest(`/api/projects/${projectId}/branches`, {
            method: "POST",
            body: JSON.stringify({ name })
        });
        elements.createBranchForm.reset();
        await loadBranches();
        await loadGraph();
        setBranchFeedback(`Created branch ${branch.name}.`);
    } catch (error) {
        setBranchFeedback(error.message, true);
    } finally {
        setBusy("create-branch", false, elements.createBranchButton);
        renderBranches();
    }
}

async function checkoutBranch() {
    const projectId = state.project?.id;
    const destinationId = elements.branchSelector.value;
    const active = activeBranch();
    if (!projectId || !destinationId || !active || state.busy.has("checkout-branch")) return;
    if (state.currentFile && elements.codeEditor.value !== state.originalContent
        && !window.confirm("Switch branches and discard unsaved editor changes?")) {
        elements.branchSelector.value = active.branchId;
        renderBranches();
        return;
    }
    setBranchFeedback("");
    setBusy("checkout-branch", true, elements.checkoutBranchButton, "Checking out…");
    try {
        const checkedOut = await apiRequest(
            `/api/projects/${projectId}/branches/${encodeURIComponent(destinationId)}/checkout`,
            { method: "POST" }
        );
        clearEditor();
        await Promise.all([loadFiles(), loadCommits(), loadGraph()]);
        await loadBranches();
        setBranchFeedback(`Checked out ${checkedOut.name}.`);
    } catch (error) {
        setBranchFeedback(error.message, true);
        await loadBranches();
    } finally {
        setBusy("checkout-branch", false, elements.checkoutBranchButton);
        renderBranches();
    }
}

async function deleteBranch() {
    const branch = selectedBranch();
    if (!state.project || !branch || branch.active || branch.defaultBranch || state.busy.has("delete-branch")) return;
    if (!window.confirm(`Delete branch “${branch.name}”? Its commits remain in other reachable histories.`)) return;
    setBranchFeedback("");
    setBusy("delete-branch", true, elements.deleteBranchButton, "Deleting…");
    try {
        await apiRequest(`/api/projects/${state.project.id}/branches/${encodeURIComponent(branch.branchId)}`, {
            method: "DELETE"
        });
        await loadBranches();
        await loadGraph();
        setBranchFeedback(`Deleted branch ${branch.name}.`);
    } catch (error) {
        setBranchFeedback(error.message, true);
    } finally {
        setBusy("delete-branch", false, elements.deleteBranchButton);
        renderBranches();
    }
}

async function mergeBranches(event) {
    event.preventDefault();
    const projectId = state.project?.id;
    const target = activeBranch();
    const sourceBranchId = elements.mergeSourceBranch.value;
    const message = elements.mergeMessage.value.trim();
    if (!projectId || !target || !sourceBranchId || !message || state.busy.has("merge-branches")) return;
    setBranchFeedback("");
    setBusy("merge-branches", true, elements.mergeBranchButton, "Merging…");
    try {
        const result = await apiRequest(
            `/api/projects/${projectId}/branches/${encodeURIComponent(target.branchId)}/merge`,
            {
                method: "POST",
                body: JSON.stringify({
                    sourceBranchId,
                    message,
                    author: elements.commitAuthor.value.trim() || null
                })
            }
        );
        if (result.status === "CONFLICTS") {
            await loadBranches();
            setBranchFeedback(`${result.conflicts.length} conflict(s) need resolution.`);
        } else {
            elements.mergeMessage.value = "";
            clearEditor();
            await Promise.all([loadFiles(), loadCommits(), loadBranches(), loadGraph()]);
            const statusText = result.status === "FAST_FORWARD" ? "Fast-forward completed." : "Merge commit created.";
            setBranchFeedback(statusText);
        }
    } catch (error) {
        setBranchFeedback(error.message, true);
    } finally {
        setBusy("merge-branches", false, elements.mergeBranchButton);
        renderBranches();
    }
}

async function resolveConflict(path, strategy, content) {
    const projectId = state.project?.id;
    const target = activeBranch();
    if (!projectId || !target || state.busy.has("resolve-conflict")) return;
    setBranchFeedback("");
    state.busy.add("resolve-conflict");
    renderPendingConflicts();
    try {
        const result = await apiRequest(
            `/api/projects/${projectId}/branches/${encodeURIComponent(target.branchId)}/resolve-conflict`,
            { method: "POST", body: JSON.stringify({ path, strategy, ...(strategy === "MANUAL" ? { content } : {}) }) }
        );
        if (result.status === "MERGED") {
            clearEditor();
            await Promise.all([loadFiles(), loadCommits(), loadGraph()]);
            setBranchFeedback(`Conflict resolved; merge commit ${shortId(result.mergeCommitId)} created.`);
        } else {
            setBranchFeedback(`Saved resolution for ${path}.`);
        }
        await loadBranches();
    } catch (error) {
        setBranchFeedback(error.message, true);
        await loadBranches();
    } finally {
        state.busy.delete("resolve-conflict");
        renderPendingConflicts();
        renderBranches();
    }
}

async function createProject(event) {
    event.preventDefault();
    if (state.busy.has("create-project")) return;
    elements.projectFormError.hidden = true;
    const formData = new FormData(elements.projectForm);
    const name = String(formData.get("name") || "").trim();
    const description = String(formData.get("description") || "").trim();

    setBusy("create-project", true, elements.createProjectSubmit, "Creating…");
    try {
        const project = await apiRequest("/api/projects", {
            method: "POST",
            body: JSON.stringify({ name, description: description || null })
        });
        elements.projectDialog.close();
        elements.projectForm.reset();
        await loadProjects(project.id);
        showToast(`Project “${project.name}” created`);
    } catch (error) {
        elements.projectFormError.textContent = error.message;
        elements.projectFormError.hidden = false;
    } finally {
        setBusy("create-project", false, elements.createProjectSubmit);
    }
}

async function deleteProject() {
    const project = state.project;
    if (!project || state.busy.has("delete-project")) return;
    const confirmed = window.confirm(
        `Delete “${project.name}” and its workspace, snapshots, and history? This cannot be undone.`
    );
    if (!confirmed) return;

    setBusy("delete-project", true, elements.deleteProjectButton, "Deleting…");
    try {
        await apiRequest(`/api/projects/${project.id}`, { method: "DELETE" });
        state.project = null;
        state.currentFile = null;
        state.originalContent = "";
        state.files = [];
        state.commits = [];
        elements.codeEditor.value = "";
        elements.editorPath.textContent = "No file selected";
        updateEditorState();
        await loadProjects();
        showToast(`Project “${project.name}” deleted`);
    } catch (error) {
        showToast(`Unable to delete project: ${error.message}`, "error");
    } finally {
        if (state.project) setBusy("delete-project", false, elements.deleteProjectButton);
        else elements.deleteProjectButton.disabled = true;
    }
}

function openProjectDialog() {
    elements.projectForm.reset();
    elements.projectFormError.hidden = true;
    elements.projectDialog.showModal();
    document.querySelector("#project-name-input").focus();
}

function openFileDialog() {
    if (!state.project) return;
    elements.fileForm.reset();
    elements.fileFormError.hidden = true;
    elements.fileDialog.showModal();
    document.querySelector("#file-path-input").focus();
}

async function createFile(event) {
    event.preventDefault();
    if (!state.project || state.busy.has("create-file")) return;
    const projectId = state.project.id;
    elements.fileFormError.hidden = true;
    const values = new FormData(elements.fileForm);
    const payload = {
        path: String(values.get("path") || "").trim(),
        content: String(values.get("content") || "")
    };

    setBusy("create-file", true, elements.createFileSubmit, "Creating…");
    try {
        const created = await apiRequest(`/api/projects/${projectId}/files`, {
            method: "POST",
            body: JSON.stringify(payload)
        });
        elements.fileDialog.close();
        elements.fileForm.reset();
        await loadFiles();
        if (state.project?.id === projectId) await openFile(created.path);
        showToast(`Created ${created.path}`);
    } catch (error) {
        elements.fileFormError.textContent = error.message;
        elements.fileFormError.hidden = false;
    } finally {
        setBusy("create-file", false, elements.createFileSubmit);
    }
}

async function saveFile() {
    if (!state.project || !state.currentFile || state.busy.has("save-file")) return;
    const path = state.currentFile;
    const projectId = state.project.id;
    const payload = { path, content: elements.codeEditor.value };
    setBusy("save-file", true, elements.saveFileButton, "Saving…");
    try {
        const saved = await apiRequest(`/api/projects/${projectId}/files`, {
            method: "PUT",
            body: JSON.stringify(payload)
        });
        if (state.project?.id === projectId && state.currentFile === path) {
            state.originalContent = payload.content;
            state.currentFile = saved.path;
            await loadFiles();
            updateEditorState();
        }
        showToast(`Saved ${saved.path}`);
    } catch (error) {
        showToast(`Unable to save file: ${error.message}`, "error");
    } finally {
        setBusy("save-file", false, elements.saveFileButton);
        updateEditorState();
    }
}

async function deleteFile() {
    if (!state.project || !state.currentFile || state.busy.has("delete-file")) return;
    const projectId = state.project.id;
    const path = state.currentFile;
    if (!window.confirm(`Delete “${path}” from the current workspace?`)) return;
    setBusy("delete-file", true, elements.deleteFileButton);
    try {
        const query = new URLSearchParams({ path });
        await apiRequest(`/api/projects/${projectId}/files?${query}`, { method: "DELETE" });
        if (state.project?.id === projectId && state.currentFile === path) clearEditor();
        if (state.project?.id === projectId) await loadFiles();
        showToast(`Deleted ${path}`);
    } catch (error) {
        showToast(`Unable to delete file: ${error.message}`, "error");
    } finally {
        setBusy("delete-file", false, elements.deleteFileButton);
        updateEditorState();
    }
}

async function createCommit() {
    if (!state.project || state.busy.has("create-commit")) return;
    const projectId = state.project.id;
    const message = elements.commitMessage.value.trim();
    if (!message) {
        elements.commitFeedback.textContent = "Enter a commit message before saving.";
        elements.commitFeedback.className = "inline-feedback is-error";
        elements.commitFeedback.hidden = false;
        elements.commitMessage.focus();
        return;
    }

    elements.commitFeedback.hidden = true;
    setBusy("create-commit", true, elements.commitButton, "Committing…");
    try {
        const commit = await apiRequest(`/api/projects/${projectId}/commits`, {
            method: "POST",
            body: JSON.stringify({
                message,
                author: elements.commitAuthor.value.trim() || null
            })
        });
        if (state.project?.id !== projectId) return;
        elements.commitMessage.value = "";
        state.pendingMerge = null;
        elements.commitFeedback.textContent = `Saved checkpoint ${shortId(commit.commitId)} · ${commit.files.length} files`;
        elements.commitFeedback.className = "inline-feedback is-success";
        elements.commitFeedback.hidden = false;
        await Promise.all([loadFiles(), loadCommits(), loadGraph()]);
        showToast(`Commit created: ${commit.message}`);
    } catch (error) {
        elements.commitFeedback.textContent = error.message;
        elements.commitFeedback.className = "inline-feedback is-error";
        elements.commitFeedback.hidden = false;
    } finally {
        setBusy("create-commit", false, elements.commitButton);
        updateCommitButton();
    }
}

function updateCommitButton() {
    elements.commitButton.disabled = !state.project
        || !elements.commitMessage.value.trim()
        || Boolean(state.pendingMerge?.pending)
        || state.busy.has("create-commit");
}

async function restoreCommit(commit) {
    if (!state.project || state.busy.has("restore")) return;
    const projectId = state.project.id;
    const confirmed = window.confirm(
        `Restore “${commit.message}” (${shortId(commit.commitId)}) to the workspace? Current files will be replaced. No new commit will be created.`
    );
    if (!confirmed) return;

    const buttons = [...elements.historyList.querySelectorAll(".restore-action")];
    buttons.forEach((button) => { button.disabled = true; });
    state.busy.add("restore");
    try {
        await apiRequest(`/api/projects/${projectId}/commits/${encodeURIComponent(commit.commitId)}/restore`, {
            method: "POST"
        });
        if (state.project?.id === projectId) {
            state.currentFile = null;
            state.originalContent = "";
            clearEditor();
            await loadFiles();
        }
        showToast(`Workspace restored to ${shortId(commit.commitId)}. No commit was created.`);
    } catch (error) {
        showToast(`Unable to restore commit: ${error.message}`, "error");
    } finally {
        state.busy.delete("restore");
        buttons.forEach((button) => { button.disabled = false; });
    }
}

async function compareCommits() {
    if (!state.project || state.busy.has("compare")) return;
    const from = elements.compareFrom.value;
    const to = elements.compareTo.value;
    if (!from || !to) return;
    state.busy.add("compare");
    updateCompareButton();
    elements.compareButton.textContent = "Comparing…";

    try {
        const query = new URLSearchParams({ from, to });
        const comparison = await apiRequest(`/api/projects/${state.project.id}/commits/compare?${query}`);
        renderComparison(comparison);
        elements.diffPanel.hidden = false;
        elements.diffPanel.scrollIntoView({ behavior: "smooth", block: "nearest" });
    } catch (error) {
        showToast(`Unable to compare commits: ${error.message}`, "error");
    } finally {
        state.busy.delete("compare");
        elements.compareButton.textContent = "Compare";
        updateCompareButton();
    }
}

function renderComparison(comparison) {
    const counts = { ADDED: 0, MODIFIED: 0, DELETED: 0, UNCHANGED: 0 };
    for (const file of comparison.files) counts[file.changeType] = (counts[file.changeType] || 0) + 1;
    elements.diffTitle.textContent = `${shortId(comparison.fromCommitId)} → ${shortId(comparison.toCommitId)}`;
    elements.diffSummary.replaceChildren();
    for (const type of ["ADDED", "MODIFIED", "DELETED", "UNCHANGED"]) {
        const badge = element("span", `diff-count ${type.toLowerCase()}`, `${counts[type]} ${type.toLowerCase()}`);
        elements.diffSummary.append(badge);
    }
    elements.diffFiles.replaceChildren();

    if (!comparison.files.length) {
        elements.diffFiles.append(element("div", "history-empty", "These commits contain no files."));
        return;
    }

    for (const file of comparison.files) {
        const type = String(file.changeType || "UNCHANGED").toLowerCase();
        const block = element("article", `diff-file ${type}`);
        const heading = element("div", "diff-file-heading");
        const path = element("span", "diff-file-path", file.path);
        const label = element("span", "change-label", file.changeType);
        heading.append(path, label);
        block.append(heading);

        if (file.changeType === "MODIFIED") {
            const diffLines = element("div", "diff-lines");
            if (Array.isArray(file.diff) && file.diff.length > 0) {
                for (const line of file.diff) {
                    const lineClass = line.startsWith("+ ")
                        ? "diff-line is-added"
                        : line.startsWith("- ") ? "diff-line is-removed" : "diff-line";
                    diffLines.append(element("span", lineClass, line));
                }
            } else {
                diffLines.append(element("div", "diff-no-lines", "Binary or non-UTF-8 content changed."));
            }
            block.append(diffLines);
        } else if (file.changeType !== "UNCHANGED") {
            block.append(element("div", "diff-no-lines", "File content is represented by its snapshot hash."));
        }
        elements.diffFiles.append(block);
    }
}

function registerEvents() {
    document.querySelector("#new-project-button").addEventListener("click", openProjectDialog);
    document.querySelector("#empty-create-project-button").addEventListener("click", openProjectDialog);
    elements.deleteProjectButton.addEventListener("click", deleteProject);
    elements.newFileButton.addEventListener("click", openFileDialog);
    elements.projectForm.addEventListener("submit", createProject);
    elements.fileForm.addEventListener("submit", createFile);
    elements.saveFileButton.addEventListener("click", saveFile);
    elements.deleteFileButton.addEventListener("click", deleteFile);
    elements.commitButton.addEventListener("click", createCommit);
    elements.commitMessage.addEventListener("input", updateCommitButton);
    elements.createBranchForm.addEventListener("submit", createBranch);
    elements.branchSelector.addEventListener("change", renderBranches);
    elements.checkoutBranchButton.addEventListener("click", checkoutBranch);
    elements.deleteBranchButton.addEventListener("click", deleteBranch);
    elements.mergeBranchForm.addEventListener("submit", mergeBranches);
    elements.mergeSourceBranch.addEventListener("change", renderBranches);
    elements.mergeMessage.addEventListener("input", renderBranches);
    elements.codeEditor.addEventListener("input", updateEditorState);
    elements.codeEditor.addEventListener("keydown", (event) => {
        if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === "s") {
            event.preventDefault();
            saveFile();
        }
        if (event.key === "Tab") {
            event.preventDefault();
            const start = elements.codeEditor.selectionStart;
            const end = elements.codeEditor.selectionEnd;
            elements.codeEditor.setRangeText("    ", start, end, "end");
            updateEditorState();
        }
    });
    elements.compareFrom.addEventListener("change", updateCompareButton);
    elements.compareTo.addEventListener("change", updateCompareButton);
    elements.compareButton.addEventListener("click", compareCommits);
    document.querySelector("#graph-zoom-out").addEventListener("click", () => updateGraphZoom(-0.1));
    document.querySelector("#graph-zoom-in").addEventListener("click", () => updateGraphZoom(0.1));
    document.querySelector("#graph-zoom-reset").addEventListener("click", () => updateGraphZoom(0));
    document.querySelector("#close-diff-button").addEventListener("click", () => {
        elements.diffPanel.hidden = true;
    });
    document.querySelectorAll("[data-close-dialog]").forEach((button) => {
        button.addEventListener("click", () => {
            const target = document.getElementById(button.dataset.closeDialog);
            if (target?.open) target.close();
        });
    });
    [elements.projectDialog, elements.fileDialog].forEach((dialog) => {
        dialog.addEventListener("click", (event) => {
            if (event.target === dialog) dialog.close();
        });
    });
    window.addEventListener("beforeunload", (event) => {
        if (state.currentFile && elements.codeEditor.value !== state.originalContent) {
            event.preventDefault();
            event.returnValue = "";
        }
    });
}

async function startDashboard() {
    registerEvents();
    updateCommitButton();
    await checkHealth();
    await loadProjects();
}

startDashboard();
