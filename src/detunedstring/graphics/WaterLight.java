package detunedstring.graphics;

import arc.Core;
import arc.graphics.Gl;
import arc.graphics.gl.FrameBuffer;
import arc.graphics.gl.Shader;
import arc.math.geom.Rect;
import arc.util.Log;
import arc.util.Reflect;

import static mindustry.Vars.*;

/** Reuse the stock light map. Its alpha already includes visible unit, block and effect lights. */
final class WaterLight implements Runnable {
    static final String setting = "detuned-string-reflection-light";
    private final Rect area = new Rect();
    private FrameBuffer map;
    private boolean tried, sample;
    private long captured = -2;
    private float darkness;

    void clear() {
        captured = -2;
        sample = false;
    }

    void begin(boolean reflecting, boolean bounce) {
        boolean active = enableLight && renderer.lights.enabled();
        darkness = active && reflecting && Core.settings.getBool(setting, false) ? state.rules.ambientLight.a : 0f;
        if (!active || (darkness <= 0f && !bounce)) {
            clear();
            return;
        }
        if (!tried) {
            tried = true;
            try {
                // v160.8 exposes the light queue but not its finished texture.
                map = Reflect.get(renderer.lights, "buffer");
            } catch (RuntimeException ex) {
                Log.warn("[detuned-string] Using ambient light alone for reflections: @", ex.getMessage());
            }
        }
        // The surface renders before Layer.light. Only use the last completed
        // frame, in its own world coordinates, including after a pan or zoom.
        sample = map != null && captured >= 0 && captured == Core.graphics.getFrameId() - 1;
        if (map != null) renderer.lights.add(this);
    }

    @Override public void run() {
        if (!map.isBound()) return;
        Core.camera.bounds(area);
        captured = Core.graphics.getFrameId();
    }

    void uniforms(Shader shader) {
        shader.setUniformf("u_darkness", darkness);
        if (darkness > 0f) mapUniforms(shader);
    }

    void mapUniforms(Shader shader) {
        if (sample) {
            map.getTexture().bind(5);
            Gl.activeTexture(Gl.texture0);
            shader.setUniformi("u_lights", 5);
            shader.setUniformf("u_lightArea", area.x, area.y, 1f / area.width, 1f / area.height);
        } else {
            shader.setUniformf("u_lightArea", 0f, 0f, 0f, 0f);
        }
    }
}
