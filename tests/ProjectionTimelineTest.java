package com.z2846852.notelight;

public final class ProjectionTimelineTest {
    private static void check(boolean condition, String why) {
        if (!condition) throw new AssertionError(why);
    }

    private static void press(NoteTimeline t, long now, int key, long id, float level) {
        t.accept(now, new int[]{key}, new float[]{key}, new float[]{level}, new long[]{id}, 1);
    }

    private static void keyboard() {
        PianoLayout layout = new PianoLayout();
        for (int[] size : new int[][]{{1920,1080},{2340,1080},{640,360},{360,800},{3840,2160}}) {
            layout.resize(size[0], size[1]);
            check(layout.hit(0, layout.top) == -1, "left gutter");
            check(layout.hit(size[0], layout.top) == -1, "right gutter");
            int whites = 0;
            for (int key = 21; key <= 108; key++) {
                float x = layout.x(key);
                check(layout.hit(x, layout.top + 1) == key, "light/touch disagreement at " + key);
                if (!PianoLayout.black(key)) {
                    whites++;
                    check(layout.hit(x - .43f * layout.keyWidth, layout.bottom - 1) == key,
                            "black key hit outside its height");
                }
                if (key > 21) check(layout.x(key - 1) < x, "non-monotonic position");
            }
            check(whites == 52, "wrong key count");
        }
    }

    public static void main(String[] args) {
        keyboard();
        NoteTimeline t = new NoteTimeline();
        for (int n = 0; n < 5000; n += 20) press(t, n, 60, 1, .7f);
        check(t.size() == 1 && t.get(0).start == 0 && t.get(0).held(), "hold re-triggered");
        t.accept(5000, new int[]{64,60}, new float[]{64.1f,60.3f}, new float[]{.8f,.1f},
                new long[]{2,1}, 2);
        check(t.size() == 2 && t.active(60).pitch > 60 && t.active(60).level < .7f,
                "reorder, bend or dynamics lost");
        press(t,5020,60,3,.9f);
        check(t.size() == 3 && t.get(0).end == 5020 && t.get(1).end == 5020, "re-attack");
        press(t,4990,21,4,1);
        check(t.active(21) == null && t.active(60).id == 3, "stale frame");
        t.advance(5200);
        check(t.active(60) == null && t.get(2).end == 5200, "stuck microphone");
        check(t.get(2).glow(5300) > 0 && t.get(2).glow(5500) == 0, "release envelope");
        t.advance(8400);
        check(t.size() == 0, "history did not drain");
        for (int i = 0; i < 1000; i++) {
            t.accept(8500 + i, new int[]{21,108}, new float[]{21,108}, new float[]{.7f,.7f},
                    new long[]{7,8+i}, 2);
        }
        check(t.size() == 208 && t.active(21).start == 8500 && t.active(108).id == 1007,
                "bounded history evicted a held key");
        t.clear();
        check(t.size() == 0 && t.active(21) == null && t.active(108) == null, "source reset");
        System.out.println("Projection timeline and keyboard passed");
    }
}
