package detunedstring.graphics;

import arc.Core;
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
    private static final Blending add = new Blending(Gl.one, Gl.one, Gl.zero, Gl.one);
    private final WaterProjection surface;
    private final Mat saved = new Mat();
    private final Seq<Pass> passes = new Seq<>();
    private final float[] quad = new float[24];
    private final float[] hits = new float[12 * 4];
    private int hitCount;
    private Shader step, wake;
    private Runnable ribbons;
    private FrameBuffer current, next, input;
    private int left, bottom, width, height, originX, originY, steps;
    private float last, until;
    private boolean active, firstStep, fresh = true;
    int mode;

    WaterWaves(WaterProjection surface) {
        this.surface = surface;
    }

    // Extend the installed liquid shader's sampling coordinates, preserving its
    // colour, animation, noise and highlights. Leave custom replacements alone.
    private static String extend(String source) {
        int main = source.indexOf("void main()");
        if (main < 0) throw new IllegalArgumentException("Unknown liquid shader");
        return source.substring(0, main) + common() + "\nvec2 waveUV;\n" +
            source.substring(main).replace("void main()", "void drawLiquid()").replace("v_texCoords", "waveUV") +
            "\nvoid main(){\n" +
            "    vec4 field = waveField(v_texCoords * u_resolution + u_campos);\n" +
            "    waveUV = v_texCoords + field.xy / u_resolution;\n" +
            "    drawLiquid();\n" +
            "    gl_FragColor.rgb *= 1.0 + field.z;\n" +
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
                extend(Shaders.getShaderFi(name + ".frag").readString()));
            this.layer = layer;
            original = layer.shader;
        }

        @Override public void loadNoise() {
            // Already loaded by the native SurfaceShader.
        }

        @Override public void apply() {
            super.apply();
            uniforms(this);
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
        if (active && current != null) {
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
        restore();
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

    boolean schedule(float time, boolean sailing) {
        restore();
        if (sailing || hitCount > 0) until = time + 125f;
        active = available() && time < until;
        if (!active) {
            fresh = true;
            hitCount = 0;
            return false;
        }
        // Snap to whole tiles. Scrolling copies the overlapping world area,
        // never a screen-space stretch. Keep a margin for off-camera sources.
        int w = Mathf.ceil((Core.camera.width + 192f) / (64f * spacing)) * 64;
        int h = Mathf.ceil((Core.camera.height + 192f) / (64f * spacing)) * 64;
        if (w > 2048 || h > 2048) {
            clear();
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
        float z = Draw.z();
        Draw.draw(Layer.floor - 0.05f, this::render);
        Draw.draw(Layer.floor + 0.002f, this::restore);
        Draw.z(z);
        return true;
    }

    private void render() {
        if (!active) return;
        if (steps > 0) {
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
            for (int y = y0; y < y1; y++) {
                int start = x0, alpha = 0;
                for (int x = x0; x <= x1; x++) {
                    int next = x == x1 ? 0 : medium(x, y);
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
            if (hitCount > 0) {
                mode = 2;
                Draw.shader(wake);
                for (int i = 0; i < hitCount; i += 4) {
                    for (int k = 0; k < 4; k++) {
                        float x = k < 2 ? -1 : 1, y = k == 1 || k == 2 ? 1 : -1;
                        int p = k * 6;
                        quad[p] = hits[i] + x * hits[i + 2];
                        quad[p + 1] = hits[i + 1] + y * hits[i + 2];
                        quad[p + 2] = Color.toFloatBits(hits[i + 3], 0f, 0f, 1f);
                        quad[p + 3] = x;
                        quad[p + 4] = y;
                    }
                    Draw.vert(Core.atlas.white().texture, quad, 0, 24);
                }
                Draw.shader();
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
