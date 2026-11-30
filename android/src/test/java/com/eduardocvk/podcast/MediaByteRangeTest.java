package com.eduardocvk.podcast;

public final class MediaByteRangeTest {
    public static void main(String[] args) {
        check(null, 100, 0, 100, false);
        check("bytes=0-", 100, 0, 100, true);
        check("bytes=40-49", 100, 40, 10, true);
        check("bytes=40-500", 100, 40, 60, true);
        check("bytes=-10", 100, 90, 10, true);
        check("BYTES=-1000", 100, 0, 100, true);
        for (String invalid : new String[]{ "bytes=100-", "bytes=3-2", "bytes=-0", "bytes=-", "bytes=0-1,4-5", "bytes=9223372036854775808-", "items=1-2" }) {
            if (MediaByteRange.parse(invalid, 100) != null) throw new AssertionError(invalid);
        }
        if (MediaByteRange.parse(null, 0) != null) throw new AssertionError("Empty file");
        System.out.println("MediaByteRange: 14 cases passed");
    }

    private static void check(String header, long bytes, long start, long length, boolean partial) {
        MediaByteRange range = MediaByteRange.parse(header, bytes);
        if (range == null || range.start != start || range.length != length || range.partial != partial) {
            throw new AssertionError("Unexpected range for " + header);
        }
    }
}
