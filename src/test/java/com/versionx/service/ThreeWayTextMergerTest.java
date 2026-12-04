package com.versionx.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThreeWayTextMergerTest {

    private final ThreeWayTextMerger merger = new ThreeWayTextMerger();

    @Test
    void combinesNonOverlappingLineEditsAndPreservesTrailingNewline() {
        ThreeWayTextMerger.MergeTextResult result = merger.merge(
                "first\nsecond\nthird\n",
                "FIRST\nsecond\nthird\n",
                "first\nsecond\nTHIRD\n"
        );

        assertTrue(result.successful());
        assertEquals("FIRST\nsecond\nTHIRD\n", result.content());
    }

    @Test
    void acceptsIdenticalEditsFromBothBranches() {
        ThreeWayTextMerger.MergeTextResult result = merger.merge(
                "before\nafter",
                "changed\nafter",
                "changed\nafter"
        );

        assertTrue(result.successful());
        assertEquals("changed\nafter", result.content());
    }

    @Test
    void reportsOverlappingEditsAsConflicts() {
        ThreeWayTextMerger.MergeTextResult result = merger.merge(
                "before\nafter",
                "source\nafter",
                "target\nafter"
        );

        assertFalse(result.successful());
    }

    @Test
    void reportsAmbiguousInsertionsAtAnEditedBoundaryAsConflicts() {
        ThreeWayTextMerger.MergeTextResult result = merger.merge(
                "first\nsecond",
                "inserted\nfirst\nsecond",
                "changed\nsecond"
        );

        assertFalse(result.successful());
    }
}
