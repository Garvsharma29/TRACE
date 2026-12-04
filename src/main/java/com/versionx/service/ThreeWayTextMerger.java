package com.versionx.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class ThreeWayTextMerger {

    private static final long MAX_LCS_CELLS = 1_000_000;

    public MergeTextResult merge(String baseText, String sourceText, String targetText) {
        String[] base = lines(baseText);
        String[] source = lines(sourceText);
        String[] target = lines(targetText);
        List<Edit> sourceEdits = edits(base, source);
        List<Edit> targetEdits = edits(base, target);
        List<Edit> combined = new ArrayList<>(sourceEdits);

        for (Edit targetEdit : targetEdits) {
            boolean duplicate = false;
            for (Edit sourceEdit : sourceEdits) {
                if (sourceEdit.equals(targetEdit)) {
                    duplicate = true;
                    break;
                }
                if (overlaps(sourceEdit, targetEdit)) {
                    return new MergeTextResult(false, null);
                }
            }
            if (!duplicate) combined.add(targetEdit);
        }

        combined.sort(Comparator.comparingInt(Edit::start).thenComparingInt(Edit::end));
        List<String> merged = new ArrayList<>();
        int cursor = 0;
        for (Edit edit : combined) {
            if (edit.start() < cursor) return new MergeTextResult(false, null);
            appendLines(merged, base, cursor, edit.start());
            appendLines(merged, edit.replacement(), 0, edit.replacement().length);
            cursor = edit.end();
        }
        appendLines(merged, base, cursor, base.length);
        return new MergeTextResult(true, String.join("\n", merged));
    }

    private List<Edit> edits(String[] base, String[] changed) {
        if ((long) base.length * changed.length > MAX_LCS_CELLS) {
            if (java.util.Arrays.equals(base, changed)) return List.of();
            return List.of(new Edit(0, base.length, changed));
        }

        int[][] lcs = new int[base.length + 1][changed.length + 1];
        for (int baseIndex = base.length - 1; baseIndex >= 0; baseIndex--) {
            for (int changedIndex = changed.length - 1; changedIndex >= 0; changedIndex--) {
                lcs[baseIndex][changedIndex] = base[baseIndex].equals(changed[changedIndex])
                        ? lcs[baseIndex + 1][changedIndex + 1] + 1
                        : Math.max(lcs[baseIndex + 1][changedIndex], lcs[baseIndex][changedIndex + 1]);
            }
        }

        List<Edit> edits = new ArrayList<>();
        int baseIndex = 0;
        int changedIndex = 0;
        int editStart = -1;
        int editEnd = -1;
        List<String> replacement = new ArrayList<>();
        while (baseIndex < base.length || changedIndex < changed.length) {
            if (baseIndex < base.length && changedIndex < changed.length
                    && base[baseIndex].equals(changed[changedIndex])) {
                if (editStart >= 0) {
                    edits.add(new Edit(editStart, editEnd, replacement.toArray(String[]::new)));
                    editStart = -1;
                    replacement.clear();
                }
                baseIndex++;
                changedIndex++;
            } else if (baseIndex < base.length
                    && (changedIndex == changed.length
                    || lcs[baseIndex + 1][changedIndex] >= lcs[baseIndex][changedIndex + 1])) {
                if (editStart < 0) editStart = baseIndex;
                baseIndex++;
                editEnd = baseIndex;
            } else {
                if (editStart < 0) {
                    editStart = baseIndex;
                    editEnd = baseIndex;
                }
                replacement.add(changed[changedIndex++]);
            }
        }
        if (editStart >= 0) edits.add(new Edit(editStart, editEnd, replacement.toArray(String[]::new)));
        return edits;
    }

    private boolean overlaps(Edit first, Edit second) {
        if (first.start() == first.end() && second.start() == second.end()) {
            return first.start() == second.start();
        }
        if (first.start() == first.end()) {
            return first.start() >= second.start() && first.start() <= second.end();
        }
        if (second.start() == second.end()) {
            return second.start() >= first.start() && second.start() <= first.end();
        }
        return first.start() < second.end() && second.start() < first.end();
    }

    private void appendLines(List<String> target, String[] lines, int start, int end) {
        for (int index = start; index < end; index++) {
            target.add(lines[index]);
        }
    }

    private String[] lines(String text) {
        return text.split("\n", -1);
    }

    private record Edit(int start, int end, String[] replacement) {
        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Edit edit)) return false;
            return start == edit.start && end == edit.end
                    && java.util.Arrays.equals(replacement, edit.replacement);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(start, end, java.util.Arrays.hashCode(replacement));
        }
    }

    public record MergeTextResult(boolean successful, String content) {
    }
}
