package com.eduardocvk.podcast;

import static com.eduardocvk.podcast.TransportPress.Action.*;

public final class TransportPressTest {
    private static void expect(TransportPress.Action result, TransportPress.Action expected) {
        if (result != expected) throw new AssertionError(result + " != " + expected);
    }
    public static void main(String[] args) {
        int step = TransportPress.SKIP_SECONDS;
        if (TransportPress.target(65000, 120000, step) != 95000 ||
                TransportPress.target(65000, 120000, -step) != 35000 ||
                TransportPress.target(5000, 120000, -step) != 0 ||
                TransportPress.target(95000, 120000, step) != 119000 ||
                TransportPress.target(119500, 120000, step) != 119500) throw new AssertionError("Seek bounds");
        TransportPress press = new TransportPress();
        for (boolean ahead : new boolean[]{true, false}) {
            TransportPress.Action tap = ahead ? FORWARD : BACK;
            TransportPress.Action hold = ahead ? NEXT : PREVIOUS;
            expect(press.down(1, ahead, 0, false, false), NONE);
            expect(press.up(1, 120, false), tap);
            expect(press.timeout(), NONE);
            press.down(1, ahead, 0, false, false);
            expect(press.up(1, 800, false), hold);
            press.down(1, ahead, 0, false, false);
            expect(press.down(1, ahead, 200, true, false), NONE);
            expect(press.down(1, ahead, 500, true, true), hold);
            expect(press.down(1, ahead, 900, true, false), NONE);
            expect(press.up(1, 1200, false), NONE);
            press.down(1, ahead, 0, false, false);
            expect(press.up(1, 900, true), NONE);
            press.down(1, ahead, 0, false, false);
            expect(press.timeout(), tap);
            expect(press.up(1, 1500, false), NONE);
            press.down(1, ahead, 0, false, false);
            expect(press.down(2, ahead, 80, false, false), tap);
            expect(press.up(1, 120, false), NONE);
            expect(press.up(2, 150, false), tap);
            press.down(1, ahead, 0, false, false);
            press.reset();
            expect(press.up(1, 1000, false), NONE);
        }
        System.out.println("Transport presses passed in both directions");
    }
}
