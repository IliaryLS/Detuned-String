package detunedstring.graphics;

import arc.Core;
import arc.Events;
import arc.graphics.Blending;
import arc.graphics.Gl;
import arc.graphics.Texture;
import arc.graphics.g2d.Draw;
import arc.graphics.gl.GLOnlyTextureData;
import arc.graphics.gl.Shader;
import arc.math.Mathf;
import arc.struct.FloatSeq;
import arc.util.Buffers;
import arc.util.Log;
import detunedstring.DetunedStringMod;
import mindustry.entities.part.DrawPart;
import mindustry.entities.part.RegionPart;
import mindustry.entities.part.ShapePart;
import mindustry.game.EventType;
import mindustry.graphics.Layer;
import mindustry.world.blocks.power.ImpactReactor;
import mindustry.world.draw.DrawBlockParts;
import mindustry.world.draw.DrawMulti;

import java.nio.IntBuffer;

import static mindustry.Vars.*;

/** Refract the already drawn world behind the original reactor and its collapse disk. */
public final class ParadoxLens extends DrawPart {
    private static final IntBuffer viewport = Buffers.newIntBuffer(16);
    private static Shader shader;
    private static Texture scene;
    private static boolean disabled;
    private final ShapePart core;
    private final RegionPart disk;
    private final FloatSeq lenses = new FloatSeq();

    public static void install() {
        if (!(content.block(DetunedStringMod.name("paradox-reactor")) instanceof ImpactReactor reactor)
            || !(reactor.drawer instanceof DrawMulti multi) || reactor.destroyBullet == null) return;
        for (var drawer : multi.drawers) {
            if (drawer instanceof DrawBlockParts parts && parts.parts.find(p -> p instanceof ShapePart) instanceof ShapePart core) {
                parts.parts.add(new ParadoxLens(core, null));
                break;
            }
        }
        var parts = reactor.destroyBullet.parts;
        if (parts.find(p -> p instanceof RegionPart r && (reactor.name + "-disk").equals(r.name)) instanceof RegionPart disk) {
            parts.add(new ParadoxLens(null, disk));
        }
        Events.on(EventType.DisposeEvent.class, event -> dispose());
    }

    private ParadoxLens(ShapePart core, RegionPart disk) {
        this.core = core;
        this.disk = disk;
        Events.run(EventType.Trigger.preDraw, lenses::clear);
    }

    @Override
    public void draw(PartParams p) {
        if (disabled || !renderer.enableEffects || !state.isGame()) return;
        if (state.rules.fog && !fogControl.isVisible(player.team(), p.x, p.y)) return;
        float radius, mass;
        if (disk == null) {
            // Follow the octagon's actual expansion and small warmup-dependent oscillations.
            float horizon = Mathf.lerp(core.radius, core.radiusTo, core.progress.getClamp(p, core.clampProgress));
            if (horizon < .35f) return;
            radius = 11.8f;
            mass = horizon / radius;
        } else {
            // The disk's native PartProgress already includes both pulses and the terminal collapse.
            float scale = disk.xScl + disk.growX * disk.growProgress.getClamp(p, disk.clampProgress);
            for (var move : disk.moves) scale += move.gx * move.progress.getClamp(p, disk.clampProgress);
            if (scale < .1f) return;
            radius = 23.25f * scale;
            mass = 6f / 23.25f; // 24 source pixels from the disk's centre to the black edge.
        }
        var camera = Core.camera;
        if (Math.abs(p.x - camera.position.x) > camera.width / 2f + radius ||
            Math.abs(p.y - camera.position.y) > camera.height / 2f + radius) return;
        // PartParams is shared. Snapshot values, then batch the copies before native bloom starts at 99.98.
        lenses.add(p.x, p.y, radius, mass);
        if (lenses.size == 4) {
            float z = Draw.z();
            Draw.draw(disk == null ? Layer.blockOver - .1f : Layer.bullet - .1f, this::render);
            // Draw.draw changes the current layer. The reactor's top and glow still follow this part.
            Draw.z(z);
        }
    }

    private void render() {
        try {
            if (disabled || lenses.isEmpty()) return;
            Draw.flush();
            // Query the active viewport, which can be the pixelation target or a map screenshot.
            Gl.getIntegerv(Gl.viewport, viewport);
            int width = viewport.get(2), height = viewport.get(3);
            var camera = Core.camera;
            float sx = width / camera.width, sy = height / camera.height;
            int x0 = width, y0 = height, x1 = 0, y1 = 0;
            float[] data = lenses.items;
            for (int i = 0; i < lenses.size; i += 4) {
                float x = data[i] = (data[i] - camera.position.x) * sx + width * .5f;
                float y = data[i + 1] = (data[i + 1] - camera.position.y) * sy + height * .5f;
                float r = data[i + 2];
                x0 = Math.min(x0, Math.max(0, Mathf.floor(x - r * sx) - 1));
                y0 = Math.min(y0, Math.max(0, Mathf.floor(y - r * sy) - 1));
                x1 = Math.max(x1, Math.min(width, Mathf.ceil(x + r * sx) + 1));
                y1 = Math.max(y1, Math.min(height, Mathf.ceil(y + r * sy) + 1));
            }
            if (x1 <= x0 || y1 <= y0) return;
            capture(viewport.get(0) + x0, viewport.get(1) + y0, x1 - x0, y1 - y0);
            shader.bind();
            shader.setUniformi("u_texture", 0);
            shader.setUniformf("u_crop", 1f / scene.width, 1f / scene.height, x1 - x0, y1 - y0);
            Blending.normal.apply();
            for (int i = 0; i < lenses.size; i += 4) {
                float x = data[i], y = data[i + 1], radius = data[i + 2];
                float rx = radius * sx, ry = radius * sy;
                shader.setUniformf("u_quad", 2f * x / width - 1f, 2f * y / height - 1f, 2f * rx / width, 2f * ry / height);
                shader.setUniformf("u_source", x - x0, y - y0, rx, ry);
                shader.setUniformf("u_lens", data[i + 3], disk == null ? 0f : 1f);
                Draw.blit(scene, shader);
            }
        } catch (RuntimeException ex) {
            disabled = true;
            dispose();
            Log.warn("[detuned-string] Paradox refraction unavailable: @", ex.getMessage());
        } finally {
            Draw.getBlend().apply();
            lenses.clear();
        }
    }

    /** One GPU copy per active layer, shared across all visible reactors. No readback or world redraw. */
    private static void capture(int x, int y, int w, int h) {
        if (shader == null) shader = new Shader(tree.get("shaders/detuned-string-lens.vert"),
            tree.get("shaders/detuned-string-lens.frag"));
        if (scene == null || w > scene.width || h > scene.height) {
            int width = Math.max(scene == null ? 0 : scene.width, (w + 127) / 128 * 128);
            int height = Math.max(scene == null ? 0 : scene.height, (h + 127) / 128 * 128);
            if (scene != null) scene.dispose();
            scene = new Texture(new GLOnlyTextureData(width, height, 0, Gl.rgba, Gl.rgba, Gl.unsignedByte));
            scene.setFilter(Texture.TextureFilter.linear);
        }
        scene.bind(0);
        Gl.copyTexSubImage2D(Gl.texture2d, 0, 0, 0, x, y, w, h);
    }

    private static void dispose() {
        if (scene != null) scene.dispose();
        if (shader != null) shader.dispose();
        scene = null;
        shader = null;
    }
}
