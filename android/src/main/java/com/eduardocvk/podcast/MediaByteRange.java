package com.eduardocvk.podcast;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class MediaByteRange {
    private static final Pattern BYTES = Pattern.compile("bytes=(\\d*)-(\\d*)", Pattern.CASE_INSENSITIVE);
    final long start;
    final long length;
    final boolean partial;

    private MediaByteRange(long start, long length, boolean partial) {
        this.start = start;
        this.length = length;
        this.partial = partial;
    }

    static MediaByteRange parse(String header, long size) {
        if (size <= 0) return null;
        if (header == null) return new MediaByteRange(0, size, false);
        Matcher match = BYTES.matcher(header.trim());
        if (!match.matches()) return null;
        String first = match.group(1);
        String last = match.group(2);
        try {
            if (first.isEmpty()) {
                if (last.isEmpty()) return null;
                long suffix = Math.min(size, Long.parseLong(last));
                return suffix > 0 ? new MediaByteRange(size - suffix, suffix, true) : null;
            }
            long start = Long.parseLong(first);
            long end = last.isEmpty() ? size - 1 : Math.min(size - 1, Long.parseLong(last));
            return start <= end ? new MediaByteRange(start, end - start + 1, true) : null;
        } catch (NumberFormatException exception) { return null; }
    }
}
