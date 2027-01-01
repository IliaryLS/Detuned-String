package detunedstring.graphics;

import arc.Core;
import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.Gl;
import arc.graphics.Texture;
import arc.graphics.g2d.Batch;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.FrameBuffer;
import arc.graphics.gl.Shader;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.struct.FloatSeq;
import arc.struct.IntIntMap;
import arc.struct.IntSeq;
import arc.struct.Seq;
import arc.util.Log;
import mindustry.gen.Mechc;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;

import static mindustry.Vars.state;

/** v160.8 disc lights lose their draw layer when queued. Attach altitude to
 * the original disc vertices without changing the light queue or unit types. */
final class WaterFlightLights extends Batch {
    private final IntIntMap heads = new IntIntMap();
    private final FloatSeq lamps = new FloatSeq();
    private final Vec2 offset = new Vec2(), forward = new Vec2();
    private final IntSeq next = new IntSeq();
    private final Seq<TextureRegion> bodies = new Seq<>();
    private final FloatSeq poses = new FloatSeq();
    private FrameBuffer air;
    private boolean failed, sampled, cruising;
    private Batch original;
    private WaterLampCache cache;
    private TextureRegion disc;

    void clear() {
        bodies.clear();
        poses.clear();
        sampled = false;
        cruising = true;
        heads.clear();
        lamps.clear();
        next.clear();
    }

    // Match the lower corner Arc receives, avoiding rounding when the source
    // passes from one tile to another. Consume each matching lamp only once.
    private static int key(float x, float y) {
        return 31 * Float.floatToIntBits(x) + Float.floatToIntBits(y);
    }

    void add(Unit u) {
        var type = u.type;
        float radius = type.lightRadius;
        if (u.elevation <= 0f) return;
        float x = u.x, y = u.y;
        if (u instanceof Mechc mech) {
            // UnitType.draw moves the chassis and its light together, then
            // restores the unit. Reproduce the two offsets without moving it.
            float stride = mech.walkExtend(true);
            float side = Mathf.sin(stride, 2f / Mathf.PI, 1f) * type.mechSideSway;
            float front = Mathf.sin(stride, 1f / Mathf.PI, 1f) * type.mechFrontSway;
            offset.trns(mech.baseRotation(), 0f, Mathf.lerp(side, 0f, u.elevation));
            offset.add(forward.trns(mech.baseRotation() + 90f, 0f, Mathf.lerp(front, 0f, u.elevation)));
            x += offset.x;
            y += offset.y;
        }
        // Layers encode ordering, not metres. Map the two stock flight
        // planes to 1.9 and 3.2 tiles, interpolating custom flight layers.
        float layer = Mathf.clamp((type.flyingLayer - Layer.flyingUnitLow) / (Layer.flyingUnit - Layer.flyingUnitLow));
        float z = Mathf.lerp(1.9f, 3.2f, layer) * Mathf.clamp(u.elevation);
        var body = type.shadowRegion != null && type.shadowRegion.found() ? type.shadowRegion : type.region;
        if (body != null && body.found()) {
            if (z != 1.9f && z != 3.2f) cruising = false;
            bodies.add(body);
            poses.add(x, y, u.rotation - 90f, z);
        }
        if (!state.rules.unitLight || radius <= 0f) return;
        var c = type.lightColor;
        x -= radius;
        y -= radius;
        next.add(heads.put(key(x, y), next.size, -1));
        lamps.add(x, y, radius * 2f, Color.toFloatBits(c.r, c.g, c.b, type.lightOpacity));
        lamps.add(z);
    }

    private float height(float x, float y, float size) {
        float[] data = lamps.items;
        for (int i = heads.get(key(x, y), -1); i >= 0; i = next.get(i)) {
            int p = i * 5;
            if (data[p] != x || data[p + 1] != y || data[p + 2] != size || data[p + 3] != colorPacked
                || data[p + 4] == 0f) continue;
            float z = data[p + 4];
            data[p + 4] = 0f;
            return z;
        }
        return 0f;
    }

    // The lit surface under the cursor can be an airframe even if its own
    // lamp is disabled. Keep the highest visible silhouette per light texel.
    void receivers() {
        if (failed || bodies.isEmpty()) return;
        int w = Mathf.clamp(Core.graphics.getWidth() / 4, 1, 1024);
        int h = Mathf.clamp(Core.graphics.getHeight() / 4, 1, 1024);
        try {
            if (air == null) air = new FrameBuffer(w, h);
            else air.resize(w, h);
        } catch (RuntimeException ex) {
            failed = true;
            Log.warn("[detuned-string] Airborne receiver mask unavailable: @", ex.getMessage());
            return;
        }
        Draw.flush();
        Blending previous = Draw.getBlend();
        air.begin(Color.clear);
        try {
            Draw.blend(Blending.normal);
            Gl.blendEquationSeparate(Gl.funcAdd, Gl.max);
            Draw.mixcol();
            for (int i = 0, p = 0; i < bodies.size; i++, p += 4) {
                float[] pose = poses.items;
                Draw.color(1f, 1f, 1f, pose[p + 3] / 4f);
                Draw.rect(bodies.get(i), pose[p], pose[p + 1], pose[p + 2]);
            }
            Draw.flush();
            sampled = true;
        } finally {
            Draw.reset();
            Gl.blendEquationSeparate(Gl.funcAdd, Gl.funcAdd);
            Draw.blend(previous);
            previous.apply();
            air.end();
        }
    }

    void uniforms(Shader trace) {
        trace.setUniformf("u_airborne", sampled ? 1f : 0f);
        if (sampled) {
            air.getTexture().bind(2);
            Gl.activeTexture(Gl.texture0);
            trace.setUniformi("u_air", 2);
        }
    }

    @Override public void dispose() {
        restore();
        clear();
        if (air != null) air.dispose();
        air = null;
    }

    void begin(TextureRegion region, WaterLampCache lamps) {
        cache = lamps;
        disc = region;
        original = Core.batch;
        Draw.batch(this);
    }

    // Only the final native circle loop runs through this adapter. Forward to
    // the existing GPU batch, preserving the original order and blend state.
    @Override protected void draw(TextureRegion region, float x, float y, float ox, float oy,
                                  float w, float h, float rotation) {
        Core.batch = original;
        try {
            float tag = mixColorPacked;
            if (region == disc && w == h) {
                float z = height(x, y, w);
                if (z > 0f) tag = Color.toFloatBits(z / 4f, 0f, 1f, 0f);
                else if ((Float.floatToRawIntBits(colorPacked) >>> 24) != 0) tag = cache.tag(x, y, w, tag, cruising);
            }
            Draw.color(colorPacked);
            Draw.mixcol(tag);
            Draw.rect(region, x + w / 2f, y + h / 2f, w, h, ox, oy, rotation);
        } finally {
            Core.batch = this;
        }
    }

    @Override protected void draw(Texture texture, float[] vertices, int offset, int count) {
        Core.batch = original;
        try {
            Draw.vert(texture, vertices, offset, count);
        } finally {
            Core.batch = this;
        }
    }

    @Override protected void flush() {
        Core.batch = original;
        try {
            Draw.flush();
        } finally {
            Core.batch = this;
        }
    }

    // LightRenderer re-enables sorting just before unbinding the light map.
    @Override protected void setSort(boolean sort) {
        if (sort) restore();
    }

    void restore() {
        if (Core.batch != this) return;
        Core.batch = original;
        original = null;
        Draw.reset();
        Draw.sort(true);
    }
}
