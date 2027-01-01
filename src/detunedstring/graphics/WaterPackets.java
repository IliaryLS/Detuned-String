package detunedstring.graphics;

import arc.graphics.Color;
import arc.math.Mathf;

import static mindustry.Vars.*;

/** Bounded, world-space samples of the radiated bow waves and screw wash.
 * The pressure solver still owns the near field, shoreline echoes and impacts. */
final class WaterPackets {
    private static final int limit = 6144;
    private static final float along = Mathf.sqrt(2f / 3f), across = Mathf.sqrt(1f / 3f);
    private final Packet[] packets = new Packet[limit];
    private int size, recycle;

    private static final class Packet {
        float x, y, nx, ny, born, radius, wavelength, phaseSpeed, groupSpeed, strength, life;
        int side; // -1/1 divergent, 0 transverse, 2 propeller wash
    }

    void clear() {
        size = recycle = 0;
    }

    boolean active() {
        return size != 0;
    }

    void emit(float x, float y, float angle, float length, float beam, float speed, float throttle,
              float interval, float now) {
        float spread = WaterSettings.spread(), turbulence = WaterSettings.turbulence();
        if ((spread == 0f && turbulence == 0f) || speed < 0.15f) return;
        var tile = world.tileWorld(x, y);
        if (tile == null || tile.floor().liquidDrop == null) return;
        float viscosity = Mathf.clamp(tile.floor().liquidDrop.viscosity);
        float medium = 1f - 0.65f * (viscosity - 0.5f);
        float life = 175f * medium;
        float c = Mathf.cosDeg(angle), s = Mathf.sinDeg(angle);
        float power = throttle * throttle;
        // Weight by distance travelled so overlapping samples integrate to
        // the same strength at different frame rates.
        float drive = power * (2f - power) * speed * interval;
        if (spread > 0f) {
            // Deep-water approximation: c_phase = U cos(theta), lambda ~ c_phase².
            // At the Kelvin cusp cos²(theta) = 2/3. In the moving frame
            // the half-speed group then trails at atan(sqrt(2)/4).
            float dispersion = WaterSettings.dispersion();
            float group = Mathf.clamp(1f - 0.5f * dispersion, 0.25f, 1f) * medium;
            float lambda = Mathf.clamp(24f * speed * speed, 9f, 44f);
            float sideWave = Math.max(7f, lambda * (1f - dispersion / 3f));
            float r = Mathf.clamp(0.35f * length + 0.32f * sideWave, 11f, 30f);
            float bx = x + c * length * 0.18f, by = y + s * length * 0.18f;
            for (int sign : Mathf.signs) {
                float offset = sign * beam * 0.85f;
                add(bx - s * offset, by + c * offset, c * along - sign * s * across,
                    s * along + sign * c * across, speed * along, group, r, sideWave,
                    0.68f * drive / r, life, now, sign);
            }
            float width = Mathf.clamp(beam * 1.18f, 12f, 34f);
            add(x - c * length * 0.35f, y - s * length * 0.35f, c, s, speed, group, width,
                lambda, 0.21f * drive / width, life, now, 0);
        }
        if (turbulence > 0f) {
            float r = Mathf.clamp(beam * 0.64f, 5f, 15f);
            add(x - c * length * 0.43f, y - s * length * 0.43f, -c, -s, 0.28f * speed,
                0.6f * medium, r, 8f, 0.27f * drive / r, life * 0.56f, now, 2);
        }
    }

    private void add(float x, float y, float nx, float ny, float phaseSpeed, float group,
                     float radius, float wavelength, float strength, float life, float now, int side) {
        if (recycle >= limit) recycle = 0;
        int index = size < limit ? size++ : recycle++;
        Packet p = packets[index];
        if (p == null) packets[index] = p = new Packet();
        p.x = x;
        p.y = y;
        p.nx = nx;
        p.ny = ny;
        p.born = now;
        p.radius = radius;
        p.wavelength = wavelength;
        p.phaseSpeed = phaseSpeed;
        p.groupSpeed = group * phaseSpeed;
        p.strength = strength;
        p.life = life;
        p.side = side;
    }

    void draw(WaterWaves waves, float now) {
        float spread = WaterSettings.spread(), turbulence = WaterSettings.turbulence();
        for (int i = size - 1; i >= 0; i--) {
            Packet p = packets[i];
            float age = now - p.born, t = age / p.life;
            float x = p.x + p.nx * p.groupSpeed * age;
            float y = p.y + p.ny * p.groupSpeed * age;
            float gain = p.side == 2 ? turbulence : spread;
            if (t >= 1f || gain == 0f || !waves.wet(x, y)) {
                packets[i] = packets[--size];
                packets[size] = p;
                continue;
            }
            // Relative phase at the moving group centre. Contributions from
            // straight steady travel agree in phase without a clock on the hull.
            float phase = (p.groupSpeed - p.phaseSpeed) * age / p.wavelength;
            float r = p.radius * (1f + (p.side == 2 ? 0.72f : 0.36f) * t);
            float amplitude = gain * p.strength * Mathf.clamp(age / 9f) * (1f - t * t) * (1f - t * t);
            if (amplitude < 0.5f / 255f) continue;
            float color = Color.toFloatBits(Mathf.clamp(amplitude), Mathf.clamp(r / (4f * p.wavelength)),
                phase - Mathf.floor(phase), 1f);
            float axis = Color.toFloatBits(0.5f + 0.5f * p.nx, 0.5f + 0.5f * p.ny, (p.side + 1) / 3f, 1f);
            waves.packet(x, y, r, color, axis);
        }
    }
}
