package detunedstring.graphics;

import arc.Core;
import arc.Events;
import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.Gl;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.gl.FrameBuffer;
import arc.graphics.gl.Shader;
import arc.math.Mat;
import arc.math.Mathf;
import arc.struct.Seq;
import arc.util.Log;
import mindustry.core.World;
import mindustry.game.EventType;
import mindustry.graphics.CacheLayer;
import mindustry.graphics.Layer;
import mindustry.graphics.Shaders;
import mindustry.world.Tile;

import static mindustry.Vars.*;

/** Local wave equation in world coordinates. No game state or entity data lives on the GPU. */
final class WaterWaves {
    static final int density = 8;
    private static final int spacing = tilesize / density;
    private static final Color zero = new Color(0x80008000);
    private static final Blending slopes = new Blending(Gl.one, Gl.one, Gl.one, Gl.one);
    private static final Blending add = new Blending(Gl.one, Gl.one, Gl.zero, Gl.one);
    private final WaterProjection surface;
    private final WaterContacts contacts;
    private final WaterWeather weather;
    final WaterExposure exposure = new WaterExposure();
    private final Sunlight sun;
    private final WaterSkybox skybox;
    final WaterPackets packets = new WaterPackets();
    private final Mat saved = new Mat();
    private final Seq<Pass> passes = new Seq<>();
    private final float[] quad = new float[24];
    private final float[] hits = new float[12 * 4];
    private int hitCount;
    private Shader step, wake;
    private Runnable ribbons;
    private FrameBuffer current, next, input, swell;
    private FrameBuffer streamlines;
    private boolean showingLines, noLines, queued;
    private boolean swellReady, noSwell;
    private int[] obstacles;
    private int maskX, maskY, stride, rows;
    private float now;
    private int left, bottom, width, height, originX, originY, steps;
    private float last, until;
    private boolean active, firstStep, fresh = true;
    private boolean chordaWater, reflectWater;
    int mode;

    WaterWaves(WaterProjection surface, WaterContacts contacts, Sunlight sun, WaterSkybox skybox) {
        this.contacts = contacts;
        weather = new WaterWeather(surface);
        Events.run(EventType.Trigger.postDraw, weather::restore);
        Events.run(EventType.Trigger.update, weather::restore);
        this.surface = surface;
        this.sun = sun;
        this.skybox = skybox;
    }

    private static String extend(String source, String name) {
        // Only expose the stock water highlight period. Keep the native strip width,
        // animation and colour, and leave unrecognised shaders unchanged.
        if (name.equals("water")) {
            source = source.replace("const float mscl = 40.0;", "uniform float mscl;");
        }
        int main = source.indexOf("void main()");
        if (main < 0) throw new IllegalArgumentException("Unknown liquid shader");
        boolean water = name.equals("water");
        return source.substring(0, main) + common() + "\nuniform vec3 u_incident;\nvec2 waveUV;\n" +
            (water ? "uniform sampler2D u_lines;\nuniform bool u_showLines;\n" +
                "uniform sampler2D u_sky;\nuniform float u_skyStrength;\nuniform vec2 u_skySpan;\nuniform float u_skyDaylight;\n" : "") +
            source.substring(main).replace("void main()", "void drawLiquid()").replace("v_texCoords", "waveUV") +
            "\nvoid main(){\n" +
            "    float foam;\n" +
            "    vec4 field = waveField(v_texCoords * u_resolution + u_campos, u_incident, foam);\n" +
            "    waveUV = v_texCoords + field.xy / u_resolution;\n" +
            "    drawLiquid();\n" +
            "    gl_FragColor.rgb *= 1.0 + field.z;\n" +
            (water ? "    if(u_skyStrength > 0.001){\n" +
            "        vec2 skyUv = clamp(vec2(0.5) + (v_texCoords - vec2(0.5)) * u_skySpan + field.xy * vec2(0.015, 0.019), vec2(0.01), vec2(0.99));\n" +
            "        vec3 skyCol = texture2D(u_sky, skyUv).rgb;\n" +
            "        float skyLuma = max(skyCol.r, max(skyCol.g, skyCol.b));\n" +
            "        float spec = smoothstep(0.60, 0.96, skyLuma);\n" +
            "        float slopeTilt = clamp(length(field.xy) * 0.24, 0.0, 0.28);\n" +
            "        float fresnel = clamp((0.30 + 0.14 * slopeTilt + 0.16 * (1.0 - u_skyDaylight)) * u_skyStrength, 0.0, 0.74);\n" +
            "        gl_FragColor.rgb = mix(gl_FragColor.rgb, skyCol, fresnel);\n" +
            "        gl_FragColor.rgb += skyCol * (spec * (0.20 + 0.22 * slopeTilt) * u_skyStrength);\n" +
            "    }\n" +
            "    if(u_showLines){\n" +
            "        vec4 lines = texture2D(u_lines, mix(v_texCoords, waveUV, 0.65));\n" +
            "        gl_FragColor.rgb = gl_FragColor.rgb * (1.0 - lines.a) + lines.rgb * vec3(0.91, 0.98, 1.0);\n" +
            "    }\n" : "") +
            "    gl_FragColor.rgb = mix(gl_FragColor.rgb, vec3(1.0), foam);\n" +
            "}\n";
    }

    static String common() {
        return tree.get("shaders/detuned-string-field.glsl").readString();
    }

    private final class Pass extends Shaders.SurfaceShader {
        final CacheLayer.ShaderLayer layer;
        final Shader original;

        Pass(CacheLayer.ShaderLayer layer, String name) {
            super(Shaders.getShaderFi("screenspace.vert").readString(),
                extend(Shaders.getShaderFi(name + ".frag").readString(), name));
            this.layer = layer;
            original = layer.shader;
        }

        @Override public void loadNoise() {
            // Already loaded by the native SurfaceShader.
        }

        @Override public void apply() {
            super.apply();
            if (layer == CacheLayer.water) {
                setUniformi("u_showLines", showingLines ? 1 : 0);
                if (showingLines) {
                    streamlines.getTexture().bind(4);
                    Gl.activeTexture(Gl.texture0);
                    setUniformi("u_lines", 4);
                }
                if (skybox != null) {
                    skybox.bindWaterUniforms(this, 5, true);
                } else {
                    setUniformf("u_skyStrength", 0f);
                }
            }
            if (layer == CacheLayer.water && hasUniform("mscl")) {
                setUniformf("mscl", chordaWater ? 48f : 40f);
            }
            uniforms(this);
            // Superpose both slope responses. Neither the wave solver nor
            // the coordinates sampled for refraction depend on sunlight.
            float gain = WaterSettings.lighting();
            if (sun.binary()) {
                float a = sun.shares.x, b = sun.shares.y;
                setUniformf("u_incident", gain * Sunlight.sy * (a * sun.primary.x + b * sun.secondary.x),
                    gain * Sunlight.sy * (a * sun.primary.y + b * sun.secondary.y), gain * (a + b));
            } else {
                setUniformf("u_incident", -0.678f * gain, -0.735f * gain, gain);
            }
        }
    }

    private void add(CacheLayer layer, Shader original, String name) {
        if (layer instanceof CacheLayer.ShaderLayer liquid && original != null && liquid.shader == original) {
            passes.add(new Pass(liquid, name));
        }
    }

    void load(Shader wake, Runnable ribbons) {
        this.wake = wake;
        this.ribbons = ribbons;
        try {
            add(CacheLayer.water, Shaders.water, "water");
            if (passes.isEmpty()) return;
            add(CacheLayer.tar, Shaders.tar, "tar");
            add(CacheLayer.cryofluid, Shaders.cryofluid, "cryofluid");
            add(CacheLayer.slag, Shaders.slag, "slag");
            add(CacheLayer.arkycite, Shaders.arkycite, "arkycite");
            step = new Shader(Shaders.getShaderFi("screenspace.vert"), tree.get("shaders/detuned-string-step.frag")) {
                @Override public void apply() {
                    input.getTexture().bind(1);
                    Gl.activeTexture(Gl.texture0);
                    setUniformi("u_input", 1);
                    setUniformf("u_pixel", 1f / width, 1f / height);
                    setUniformf("u_shift", (originX - left) / (float)spacing / width,
                        (originY - bottom) / (float)spacing / height);
                    setUniformf("u_hit", firstStep ? 1f : 0f);
                }
            };
            Log.info("[detuned-string] Wave solver ready for @ liquid shaders.", passes.size);
        } catch (RuntimeException ex) {
            Log.warn("[detuned-string] Using simple waves: @", ex.getMessage());
            dispose();
        }
    }

    void uniforms(Shader shader) {
        exposure.uniforms(shader);
        shader.setUniformf("u_surf", WaterSettings.ocean(), WaterSettings.breakers());
        shader.setUniformf("u_wind", weather.wind.x, weather.wind.y);
        boolean radiating = active && swellReady && swell != null;
        shader.setUniformf("u_radiating", radiating ? 1f : 0f);
        if (active && current != null) {
            if (radiating) {
                swell.getTexture().bind(6);
                shader.setUniformi("u_swell", 6);
            }
            current.getTexture().bind(2);
            input.getTexture().bind(3);
            Gl.activeTexture(Gl.texture0);
            shader.setUniformi("u_height", 2);
            shader.setUniformi("u_source", 3);
            shader.setUniformf("u_area", left, bottom, 1f / (width * spacing), 1f / (height * spacing));
            shader.setUniformf("u_cell", 1f / width, 1f / height);
        } else {
            shader.setUniformf("u_area", 0f, 0f, 0f, 0f);
        }
    }

    private void restore() {
        for (var pass : passes) if (pass.layer.shader == pass) pass.layer.shader = pass.original;
    }

    void clear() {
        showingLines = false;
        if (streamlines != null) streamlines.dispose();
        streamlines = null;
        restore();
        weather.clear();
        exposure.clear();
        clearSimulation();
    }

    private void clearSimulation() {
        packets.clear();
        active = false;
        fresh = true;
        until = 0;
        hitCount = 0;
        freeBuffers();
        width = height = 0;
    }

    private void freeBuffers() {
        if (current != null) current.dispose();
        if (next != null) next.dispose();
        if (input != null) input.dispose();
        current = next = input = null;
        freeSwell();
    }

    private void freeSwell() {
        if (swell != null) swell.dispose();
        swell = null;
        swellReady = false;
        obstacles = null;
    }

    void dispose() {
        clear();
        if (step != null) step.dispose();
        step = null;
        for (var pass : passes) pass.dispose();
        passes.clear();
    }

    boolean available() {
        return renderer.animateWater && step != null && passes.size > 0 &&
            passes.first().layer.shader == passes.first().original;
    }

    boolean supports(Tile tile) {
        if (tile == null || !tile.floor().isLiquid || tile.floor().liquidDrop == null) return false;
        for (var pass : passes) if (tile.floor().cacheLayer == pass.layer && pass.layer.shader == pass.original) return true;
        return false;
    }

    void hit(float x, float y, float radius, float strength) {
        if (hitCount == hits.length) return;
        hits[hitCount++] = x;
        hits[hitCount++] = y;
        hits[hitCount++] = radius;
        hits[hitCount++] = strength;
    }

    boolean active() {
        return active;
    }

    // Render only on demand, before the liquid pass. Use the floor layer as a
    // fallback when water animation is disabled or another mod owns the shader.
    void streamlines(boolean visible, Runnable draw) {
        showingLines = false;
        if (!visible) return;
        if (WaterSettings.enabled() && available() && !noLines) {
            int w = Core.graphics.getWidth(), h = Core.graphics.getHeight();
            try {
                if (streamlines == null || streamlines.getWidth() != w || streamlines.getHeight() != h) {
                    if (streamlines == null) streamlines = new FrameBuffer(w, h);
                    else streamlines.resize(w, h);
                    streamlines.getTexture().setFilter(TextureFilter.linear);
                }
                showingLines = true;
                queue();
            } catch (RuntimeException ex) {
                noLines = true;
                Log.warn("[detuned-string] Using floor current lines: @", ex.getMessage());
            }
        }
        float z = Draw.z();
        Draw.draw(showingLines ? Layer.floor - .09f : Layer.floor + .02f, () -> {
            Draw.flush();
            if (showingLines) streamlines.begin(Color.clear);
            try {
                draw.run();
                Draw.flush();
            } finally {
                if (showingLines) streamlines.end();
            }
        });
        Draw.z(z);
    }

    boolean schedule(float time, boolean sailing, boolean reflectWater) {
        this.reflectWater = reflectWater;
        queued = false;
        restore();
        boolean enabled = available();
        // Only the local height solver needs a padded, tile-aligned field.
        // The open sea and wind still run when a distant wake falls back.
        int w = Mathf.ceil((Core.camera.width + 192f) / (64f * spacing)) * 64;
        int h = Mathf.ceil((Core.camera.height + 192f) / (64f * spacing)) * 64;
        boolean fits = w <= 2048 && h <= 2048;
        weather.update(enabled, fits);
        boolean swellSea = enabled && WaterSettings.ocean() > 0f;
        var planet = state.rules.sector == null ? state.rules.planet : state.rules.sector.planet;
        chordaWater = enabled && planet != null && planet.name.equals("detuned-string-chorda");
        boolean skyReflect = enabled && reflectWater && skybox != null && skybox.enabled();
        // The spacing must not jump when a wake starts or stops on the light preset.
        boolean ambient = chordaWater || swellSea || !weather.wind.isZero() || skyReflect;
        if (swellSea) exposure.update(surface, time);
        else exposure.clear();
        now = time;
        if (!enabled || noSwell || (WaterSettings.spread() == 0f && WaterSettings.turbulence() == 0f)) {
            packets.clear();
            freeSwell();
        }
        // Keep the existing world-space field when the camera zoom changes
        // during pause. Do not consume any pending impulses before resuming.
        if (state.isPaused()) {
            active = enabled && fits && !fresh && current != null && time < until;
            steps = 0;
            if (active || ambient) queue();
            return active;
        }
        if (!fits) {
            clearSimulation();
            if (ambient) queue();
            return false;
        }
        if (sailing || hitCount > 0 || contacts.sources.size > 0 || contacts.steps.size > 0) until = time + 125f;
        // Rain ripples are smaller and use their own queue. Never shorten
        // the remaining travel of a ship wake or an impact.
        if (packets.active()) until = Math.max(until, time + 2f);
        if (weather.drops.size > 0) until = Math.max(until, time + 55f);
        active = enabled && time < until;
        if (!active) {
            fresh = true;
            hitCount = 0;
            if (ambient) queue();
            return false;
        }
        if (current == null || w > width || h > height) {
            freeBuffers();
            width = Math.max(w, width);
            height = Math.max(h, height);
            try {
                current = new FrameBuffer(width, height);
                next = new FrameBuffer(width, height);
                input = new FrameBuffer(width, height);
                for (var f : new FrameBuffer[]{current, next, input}) f.getTexture().setFilter(TextureFilter.linear);
            } catch (RuntimeException ex) {
                Log.warn("[detuned-string] Wave buffers unavailable: @", ex.getMessage());
                dispose();
                return false;
            }
            fresh = true;
        }
        if (fresh) last = time - 1f;
        steps = Mathf.clamp(Mathf.floor(time - last), 0, 5);
        if (steps > 0) last = time - (time - last) % 1f;
        queue();
        return true;
    }

    private void queue() {
        if (queued) return;
        queued = true;
        float z = Draw.z();
        Draw.draw(Layer.floor - 0.05f, this::render);
        Draw.draw(Layer.floor + 0.002f, this::restore);
        Draw.z(z);
    }

    private void render() {
        // Wind and ocean swell need no simulation buffers.
        if (active && steps > 0) {
            originX = World.toTile(Core.camera.position.x) * tilesize - width * spacing / 2;
            originY = World.toTile(Core.camera.position.y) * tilesize - height * spacing / 2;
            if (fresh) {
                current.begin(zero);
                current.end();
                left = originX;
                bottom = originY;
                fresh = false;
            }
            sources();
            radiate();
            Blending.disabled.apply();
            try {
                // Two half-ticks keep the wave speed at 1.2 world units/tick in water.
                for (int i = 0; i < steps * 2; i++) {
                    firstStep = i == 0;
                    next.begin();
                    current.blit(step);
                    next.end();
                    FrameBuffer swap = current;
                    current = next;
                    next = swap;
                    hitCount = 0;
                    left = originX;
                    bottom = originY;
                }
            } finally {
                Draw.getBlend().apply();
            }
        }
        for (var pass : passes) if (pass.layer.shader == pass.original) pass.layer.shader = pass;
    }

    private int medium(int x, int y) {
        var tile = world.tile(x, y);
        if (!supports(tile) || !surface.liquid(x, y)) return 0;
        return 2 + 2 * Math.round(126f * Mathf.clamp(tile.floor().liquidDrop.viscosity));
    }

    // Impulses (blue) act once. Pressure (red/green) acts through both
    // simulation half-steps for as long as the source stays in contact.
    private void discs(float[] data, int count, int kind) {
        mode = kind;
        Draw.shader(wake);
        for (int i = 0; i < count; i += 4) {
            float strength = data[i + 3];
            float color = Color.toFloatBits(Math.abs(strength), strength < 0f ? 1f : 0f, 0f, 1f);
            float x = data[i], y = data[i + 1], radius = data[i + 2];
            disc(x, y, radius, color);
        }
        Draw.shader();
    }

    // A half-resolution slope buffer costs one extra bilinear read on
    // active wakes. Calm water and the light preset skip this pass.
    private void radiate() {
        swellReady = false;
        if (!packets.active() || noSwell) return;
        if (swell == null) {
            try {
                swell = new FrameBuffer(width / 2, height / 2);
                swell.getTexture().setFilter(TextureFilter.linear);
            } catch (RuntimeException ex) {
                noSwell = true;
                packets.clear();
                Log.warn("[detuned-string] Using hull pressure alone: @", ex.getMessage());
                return;
            }
        }
        saved.set(Draw.proj());
        Blending blend = Draw.getBlend();
        swell.begin(Color.clear);
        try {
            Draw.proj(originX, originY, width * spacing, height * spacing);
            Draw.blend(slopes);
            mode = 5;
            Draw.shader(wake);
            packets.draw(this, now);
            Draw.flush();
            swellReady = packets.active();
        } finally {
            Draw.shader();
            mode = 0;
            Draw.blend(blend);
            Draw.proj(saved);
            swell.end();
        }
    }

    boolean wet(float x, float y) {
        return medium(World.toTile(x), World.toTile(y)) > 0;
    }

    void packet(float x, float y, float r, float color, float axis) {
        for (int k = 5; k < quad.length; k += 6) quad[k] = axis;
        disc(x, y, r, color);
    }

    // A fleet has thousands of overlapping packets. Reuse the viscosity
    // scan's summed-area table to test an entire footprint in four reads.
    private boolean openWater(float x, float y, float r) {
        if (obstacles == null || !packets.active()) return surface.clear(x, y, r);
        int l = World.toTile(x - r) - maskX, b = World.toTile(y - r) - maskY;
        int right = World.toTile(x + r) - maskX + 1, t = World.toTile(y + r) - maskY + 1;
        if (l < 0 || b < 0 || right >= stride || t > rows) return surface.clear(x, y, r);
        return obstacles[t * stride + right] - obstacles[t * stride + l] ==
               obstacles[b * stride + right] - obstacles[b * stride + l];
    }

    private void disc(float x, float y, float radius, float color) {
        if (openWater(x, y, radius)) {
            patch(x, y, radius, color, x - radius, y - radius, x + radius, y + radius);
        } else {
            // Walk out from the centre. A disc wider than a one-tile
            // breakwater must not excite the disconnected water behind it.
            for (int dir : Mathf.signs) {
                int cx = World.toTile(x), cy = World.toTile(y);
                int min = World.toTile(x - radius), max = World.toTile(x + radius);
                int end = World.toTile(y + dir * radius);
                for (int row = cy; dir * (row - end) <= 0; row += dir) {
                    if (medium(cx, row) == 0) break;
                    int left = cx, right = cx;
                    while (left > min && medium(left - 1, row) != 0) left--;
                    while (right < max && medium(right + 1, row) != 0) right++;
                    min = left;
                    max = right;
                    if (dir > 0 && row == cy) continue;
                    patch(x, y, radius, color, (left - 0.5f) * tilesize, (row - 0.5f) * tilesize,
                        (right + 0.5f) * tilesize, (row + 0.5f) * tilesize);
                }
            }
        }
    }

    private void patch(float cx, float cy, float radius, float color, float left, float bottom, float right, float top) {
        for (int k = 0; k < 4; k++) {
            float x = k < 2 ? left : right, y = k == 1 || k == 2 ? top : bottom;
            int p = k * 6;
            quad[p] = x;
            quad[p + 1] = y;
            quad[p + 2] = color;
            quad[p + 3] = (x - cx) / radius;
            quad[p + 4] = (y - cy) / radius;
        }
        Draw.vert(Core.atlas.white().texture, quad, 0, 24);
    }

    private void sources() {
        saved.set(Draw.proj());
        Blending blend = Draw.getBlend();
        input.begin(Color.clear);
        try {
            Draw.proj(originX, originY, width * spacing, height * spacing);
            Draw.blend(Blending.disabled);
            int x0 = Math.max(0, World.toTile(originX)), y0 = Math.max(0, World.toTile(originY));
            int x1 = Math.min(world.width(), World.toTile(originX + width * spacing) + 1);
            int y1 = Math.min(world.height(), World.toTile(originY + height * spacing) + 1);
            boolean buildMask = packets.active() && x1 > x0 && y1 > y0;
            if (buildMask) {
                maskX = x0;
                maskY = y0;
                stride = x1 - x0 + 1;
                rows = y1 - y0;
                int size = stride * (rows + 1);
                if (obstacles == null || obstacles.length < size) obstacles = new int[size];
                else java.util.Arrays.fill(obstacles, 0, stride, 0);
            } else {
                rows = 0;
            }
            for (int y = y0; y < y1; y++) {
                int start = x0, alpha = 0, blocked = 0;
                int index = (y - y0 + 1) * stride;
                if (buildMask) obstacles[index] = 0;
                for (int x = x0; x <= x1; x++) {
                    int next = x == x1 ? 0 : medium(x, y);
                    if (buildMask && x < x1) {
                        if (next == 0) blocked++;
                        index++;
                        obstacles[index] = obstacles[index - stride] + blocked;
                    }
                    if (next == alpha) continue;
                    if (alpha > 0) {
                        Draw.color(0f, 0f, 0f, alpha / 255f);
                        Fill.rect((x + start - 1) * tilesize / 2f, y * tilesize, (x - start) * tilesize, tilesize);
                    }
                    start = x;
                    alpha = next;
                }
            }
            // Finish the opaque viscosity mask before the additive pass.
            Draw.flush();
            Draw.blend(add);
            mode = 1;
            ribbons.run();
            if (contacts.sources.size > 0) discs(contacts.sources.items, contacts.sources.size, 4);
            // Footfalls have a separate queue so even a large walker cannot
            // consume the ordnance budget.
            if (contacts.steps.size > 0) {
                discs(contacts.steps.items, contacts.steps.size, 2);
                contacts.steps.clear();
            }
            if (hitCount > 0) discs(hits, hitCount, 2);
            if (weather.drops.size > 0) {
                discs(weather.drops.items, weather.drops.size, 2);
                weather.drops.clear();
            }
            Draw.flush();
        } finally {
            mode = 0;
            Draw.reset();
            Draw.blend(blend);
            blend.apply();
            Draw.proj(saved);
            input.end();
        }
    }
}
