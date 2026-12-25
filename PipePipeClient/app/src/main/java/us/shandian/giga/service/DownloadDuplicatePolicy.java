package us.shandian.giga.service;

/**
 * Identifies accidental duplicate downloads from the original media URL.
 *
 * URL fragments do not identify a different resource, while query parameters are preserved.
 */
final class DownloadDuplicatePolicy {
    private DownloadDuplicatePolicy() {
    }

    static boolean matches(final String firstSource, final char firstKind,
                           final String secondSource, final char secondKind) {
        if (firstKind != secondKind) return false;
        final String first = normalize(firstSource);
        final String second = normalize(secondSource);
        return first != null && second != null && first.equals(second);
    }

    private static String normalize(final String source) {
        if (source == null) return null;
        final String value = source.trim();
        if (value.isEmpty()) return null;
        final int fragment = value.indexOf('#');
        return fragment < 0 ? value : value.substring(0, fragment);
    }
}
