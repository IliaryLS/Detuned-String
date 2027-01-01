package detunedstring.graphics;

import arc.Core;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.math.Rand;
import arc.math.geom.Rect;
import arc.math.geom.Vec2;
import arc.struct.FloatSeq;
import arc.struct.ObjectMap;
import arc.util.Time;
import mindustry.gen.Groups;
import mindustry.graphics.Layer;
import mindustry.type.weather.ParticleWeather;
import mindustry.type.weather.RainWeather;

import static mindustry.Vars.*;

/** Match the client's weather visuals without changing WeatherState or its RNG. */
final class WaterWeather {
    private final WaterProjection surface;
    private final ObjectMap<RainWeather, TextureRegion[]> saved = new ObjectMap<>();
    private TextureRegion[] silent;
    private final Rand rand = new Rand();
    private final Rect spread = new Rect(), view = new Rect();
    final FloatSeq drops = new FloatSeq();
    final Vec2 wind = new Vec2();
    private float previous = Float.NaN;

    WaterWeather(WaterProjection surface) {
        this.surface = surface;
    }

    void clear() {
        restore();
        drops.clear();
        wind.setZero();
        previous = Float.NaN;
    }

    // WeatherState.drawUnder runs at debris height. Skip only its stock
    // splash sprites, preserving rain streaks, dry land flecks and sounds.
    private void hide() {
        for (var event : Groups.weather) {
            if (!(event.weather instanceof RainWeather rain) || rain.splashes == null || rain.splashes.length == 0
                || rain.splashes[0] != Core.atlas.find("splash-0")) continue;
            if (silent == null) {
                TextureRegion empty = new TextureRegion(Core.atlas.white());
                empty.width = empty.height = 0;
                silent = new TextureRegion[]{empty};
            }
            saved.put(rain, rain.splashes);
            rain.splashes = silent;
        }
    }

    void restore() {
        if (saved.isEmpty()) return;
        for (var entry : saved) if (entry.key.splashes == silent) entry.key.splashes = entry.value;
        saved.clear();
    }

    void update(boolean enabled, boolean simulateRain) {
        restore();
        if (Groups.weather.size() == 0 || !renderer.drawWeather || renderer.weatherAlpha <= 0.0001f
            || !Core.settings.getBool("showweather")) {
            clear();
            return;
        }
        if (Groups.weather.contains(w -> w.weather instanceof RainWeather)) {
            float z = Draw.z();
            Draw.draw(Layer.debris - 0.005f, this::hide);
            Draw.draw(Layer.debris + 0.005f, this::restore);
            Draw.z(z);
        }
        if (!enabled) {
            clear();
            return;
        }
        if (!simulateRain) drops.clear();
        wind.setZero();
        float time = Time.time;
        float start = Float.isNaN(previous) || time < previous ? time - 1f : Math.max(time - 5f, previous);
        previous = time;
        for (var event : Groups.weather) {
            float opacity = renderer.weatherAlpha * event.opacity * event.weather.opacityMultiplier;
            if (opacity <= 0f || event.intensity <= 0f) continue;
            if (event.weather instanceof RainWeather rain) {
                if (simulateRain && !state.isPaused() && time > start && WaterSettings.rain() > 0f) {
                    rain(rain, event.intensity, opacity, start, time, WaterSettings.rain());
                }
            } else if (event.weather instanceof ParticleWeather storm && storm.useWindVector && storm.force > 0f) {
                wind.mulAdd(event.windVector, Mathf.clamp(storm.force * 10f) * event.intensity * opacity);
            }
        }
        wind.limit(1f).scl(WaterSettings.wind());
    }

    // Weather.drawSplashes in v160.8 gives each slot a fixed phase and a
    // new world position per cycle. Displace water once per birth, even
    // at high FPS and when the camera scrolls.
    private void rain(RainWeather rain, float intensity, float opacity, float start, float time, float gain) {
        if (rain.splashTimeScale <= 0f || rain.density <= 0f) return;
        float scale = renderer.minScale();
        spread.setCentered(Core.camera.position.x, Core.camera.position.y,
            Core.graphics.getWidth() / scale, Core.graphics.getHeight() / scale).grow(rain.sizeMax);
        Core.camera.bounds(view);
        int count = Math.min(4096, (int)(spread.area() / rain.density * intensity) / 2);
        float t0 = start / rain.splashTimeScale, t1 = time / rain.splashTimeScale;
        rand.setSeed(0);
        for (int i = 0; i < count && drops.size < 96 * 4; i++) {
            float phase = rand.random(0f, 1f);
            float x = rand.random(0f, 80000f), y = rand.random(0f, 80000f);
            int cycle = (int)(t1 + phase);
            if (cycle == (int)(t0 + phase)) continue;
            x = spread.x + Mathf.mod(x + cycle * 953 - spread.x, spread.width);
            y = spread.y + Mathf.mod(y - cycle * 453 - spread.y, spread.height);
            if (!view.contains(x, y) || !surface.waterAt(x, y) || world.tileWorld(x, y).floor().liquidDrop != rain.liquid) continue;
            float size = 0.68f + 0.32f * phase;
            drops.add(x, y, 4.0f * size, 0.105f * gain * size * Mathf.clamp(opacity) * (0.55f + 0.45f * intensity));
        }
    }
}
