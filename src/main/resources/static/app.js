const state = {
    projects: [],
    project: null,
    files: [],
    commits: [],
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
        throw new Error("Cannot reach VersionX. Check that the Spring Boot application is running.");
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
    elements.projectDescription.textContent = project.description || "A local VersionX workspace.";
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
    elements.diffPanel.hidden = true;
    elements.commitFeedback.hidden = true;
    elements.commitMessage.value = "";

    await Promise.all([loadFiles(), loadCommits(), loadBranches()]);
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
        await Promise.all([loadFiles(), loadCommits()]);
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
            { method: "POST", body: JSON.stringify({ sourceBranchId, message }) }
        );
        if (result.status === "CONFLICTS") {
            await loadBranches();
            setBranchFeedback(`${result.conflicts.length} conflict(s) need resolution.`);
        } else {
            elements.mergeMessage.value = "";
            clearEditor();
            await Promise.all([loadFiles(), loadCommits(), loadBranches()]);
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
            await Promise.all([loadFiles(), loadCommits()]);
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
            body: JSON.stringify({ message })
        });
        if (state.project?.id !== projectId) return;
        elements.commitMessage.value = "";
        state.pendingMerge = null;
        elements.commitFeedback.textContent = `Saved checkpoint ${shortId(commit.commitId)} · ${commit.files.length} files`;
        elements.commitFeedback.className = "inline-feedback is-success";
        elements.commitFeedback.hidden = false;
        await Promise.all([loadFiles(), loadCommits()]);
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
