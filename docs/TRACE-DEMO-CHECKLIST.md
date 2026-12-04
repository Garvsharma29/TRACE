# Trace Demo Checklist

## Before the presentation

- [ ] Start Trace with the isolated demo database, workspace, and snapshot paths from [TRACE-DEMO-GUIDE.md](./TRACE-DEMO-GUIDE.md).
- [ ] Open `http://127.0.0.1:18088/`; confirm Smart Calculator (ID 1) and TaskFlow (ID 2) appear in Projects.
- [ ] Confirm Smart Calculator shows 6 commits and branches `main` and `feature/advanced-calculator`.
- [ ] Confirm TaskFlow shows branches `main`, `feature/task-priority`, and `feature/task-validation`.
- [ ] Confirm TaskFlow Merge Center shows one unresolved conflict in `src/main/java/TaskService.java`, source `feature/task-priority`, target `main`.
- [ ] If demonstrating live AI, set Groq credentials securely before startup and verify AI status. Never include a key in browser payloads, notes, or screenshots.
- [ ] Compile and run the Java demo tests using the commands in the guide.

## Smart Calculator walkthrough

- [ ] Open project and Explorer.
- [ ] Inspect commit history and graph.
- [ ] Open a commit and compare snapshots.
- [ ] Checkout between `main` and `feature/advanced-calculator`; show the different HEADs.
- [ ] Restore an earlier snapshot, then restore the advanced branch HEAD to return the workspace to the prepared state.

## TaskFlow walkthrough

- [ ] Inspect source files, history, graph, and three branch HEADs.
- [ ] Compare main with a feature branch.
- [ ] Open Merge Center and explain the real, persisted conflict.
- [ ] If AI is configured, request a suggestion, inspect it, and approve explicitly. Otherwise explain AI is optional and resolve manually.
- [ ] Complete the merge and verify the resulting two-parent commit.

## After the presentation

- [ ] Optionally delete Smart Calculator and TaskFlow independently through Trace's project deletion API.
- [ ] For full cleanup, stop Trace and remove only the three isolated demo directories listed in the guide.

