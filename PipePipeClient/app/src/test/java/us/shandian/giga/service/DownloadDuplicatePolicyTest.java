package us.shandian.giga.service;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DownloadDuplicatePolicyTest {
    @Test
    public void sameSourceAndKindIsADuplicate() {
        assertTrue(DownloadDuplicatePolicy.matches(
                "https://www.youtube.com/watch?v=abc", 'v',
                "https://www.youtube.com/watch?v=abc", 'v'));
    }

    @Test
    public void ignoresUrlFragmentButPreservesQuery() {
        assertTrue(DownloadDuplicatePolicy.matches(
                "https://example.com/watch?id=123#t=10", 'v',
                "https://example.com/watch?id=123#t=90", 'v'));
        assertFalse(DownloadDuplicatePolicy.matches(
                "https://example.com/watch?id=123", 'v',
                "https://example.com/watch?id=456", 'v'));
    }

    @Test
    public void audioAndVideoRemainSeparateDownloadChoices() {
        assertFalse(DownloadDuplicatePolicy.matches(
                "https://www.youtube.com/watch?v=abc", 'a',
                "https://www.youtube.com/watch?v=abc", 'v'));
    }

    @Test
    public void blankAndNullSourcesNeverMatch() {
        assertFalse(DownloadDuplicatePolicy.matches(null, 'v', null, 'v'));
        assertFalse(DownloadDuplicatePolicy.matches("", 'v', "", 'v'));
        assertFalse(DownloadDuplicatePolicy.matches("  ", 'v', "  ", 'v'));
    }

    @Test
    public void trimsAccidentalWhitespace() {
        assertTrue(DownloadDuplicatePolicy.matches(
                "  https://example.com/video/1  ", 'v',
                "https://example.com/video/1", 'v'));
    }
}
