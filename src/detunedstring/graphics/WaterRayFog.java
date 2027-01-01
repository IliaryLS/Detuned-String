package detunedstring.graphics;

import arc.math.geom.Point2;
import arc.struct.Bits;
import arc.struct.IntSeq;
import arc.util.Reflect;
import mindustry.game.Team;

import static mindustry.Vars.*;

/** Copy the visible rectangle of v160.8's live fog bitmap. The fog thread swaps
 * two buffers, so comparing references would miss an even number of updates. */
final class WaterRayFog {
    private long[] previous = new long[0];
    private boolean usePublicApi;
    private int x0, y0, x1, y1, rowWords;

    void clear() {
        previous = new long[0];
    }

    // Resolve the same bits that produced the diff. A second live read can
    // race the worker and leave a stale cell after the next buffer swap.
    boolean visible(Team team, int x, int y) {
        // A multiblock clipped to the edge may have its centre outside the
        // snapshot. Its centre is polled independently on every frame.
        if (x < x0 || y < y0 || x >= x1 || y >= y1) return fogControl.isVisibleTile(team, x, y);
        int row = world.width() * y;
        int col = ((row + x) >>> 6) - ((row + x0) >>> 6);
        return (previous[(y - y0) * rowWords + col] & (1L << (row + x))) != 0;
    }

    // The optional fast path only reads the currently published buffer. On
    // other versions reconstruct the same words via the public tile API.
    private long[] live(Team team) {
        if (!usePublicApi) {
            try {
                Object[] teams = Reflect.get(fogControl, "fog");
                if (teams == null || teams[team.id] == null) return null;
                Bits visible = Reflect.get(teams[team.id], "read");
                return Reflect.get(visible, "bits");
            } catch (RuntimeException ex) {
                usePublicApi = true;
            }
        }
        return null;
    }

    void capture(Team team, int left, int bottom, int right, int top, boolean reset, IntSeq dirty) {
        int stride = world.width();
        x0 = left;
        x1 = right;
        y0 = bottom;
        y1 = top;
        rowWords = (right - left + 126) >>> 6;
        int capacity = rowWords * (top - bottom);
        if (previous.length < capacity) previous = new long[capacity];
        boolean all = team.isAI();
        long[] words = all ? null : live(team);
        for (int y = bottom; y < top; y++) {
            int i = (y - bottom) * rowWords;
            int row = y * stride, start = row + left, end = row + right;
            for (int base = start & ~63; base < end; base += 64) {
                int lo = Math.max(0, start - base), hi = Math.min(64, end - base);
                long value;
                if (all) {
                    value = -1L;
                } else if (words != null && (base >>> 6) < words.length) {
                    value = words[base >>> 6];
                } else {
                    value = 0L;
                    for (int b = lo; b < hi; b++) {
                        if (fogControl.isVisibleTile(team, base + b - row, y)) value |= 1L << b;
                    }
                }
                long changed = (previous[i] ^ value) & (-1L << lo) & (-1L >>> (64 - hi));
                previous[i++] = value;
                if (!reset) {
                    while (changed != 0) {
                        int x = base + Long.numberOfTrailingZeros(changed) - row;
                        dirty.add(Point2.pack(x, y));
                        changed &= changed - 1;
                    }
                }
            }
        }
    }
}
