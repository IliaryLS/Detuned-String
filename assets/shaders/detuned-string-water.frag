#define HIGHP
uniform int u_mode;
varying vec3 v_wake;
varying vec3 v_water;
varying vec2 v_uv;
varying vec2 v_sun;

float rim(float x, float width){
    return 1.0 - smoothstep(0.0, width, abs(x));
}

// Convolve thin crests with a grid-sized kernel before rasterising them.
// The width ratio keeps the integrated impulse stable on narrow hulls.
float filteredRim(float x, float width){
    float pixel = 1.52 * v_water.g;
    float sigma = sqrt(width * width + pixel * pixel);
    return rim(x, sigma) * (width / sigma);
}

// R/G drive the bow and stern. B records a one-tick impact. In the
// unanimated fallback, draw the local crest directly in the liquid colour.
void main(){
    if(u_mode == 2 || u_mode == 4){
        float edge = max(0.0, 1.0 - dot(v_uv, v_uv));
        float force = edge * edge * v_wake.r;
        if(u_mode == 2){
            gl_FragColor = vec4(0.0, 0.0, force, 0.0);
            return;
        }
        // Balance the depressed centre with a raised rim. The radial profile
        // integrates to zero. The solver reads red - 0.58 * green.
        float pressure = force * (4.0 * edge - 3.0) * (1.0 - 2.0 * v_wake.g);
        gl_FragColor = vec4(0.58 * max(-pressure, 0.0), max(pressure, 0.0), 0.0, 0.0);
        return;
    }
    if(u_mode == 5){
        // Localised travelling wave. Store signed world-space slopes in
        // separate additive channels, never an illuminated strip.
        float edge = max(0.0, 1.0 - dot(v_uv, v_uv));
        vec2 n = v_water.rg * 2.0 - 1.0;
        float arg = 6.2831853 * (4.0 * v_wake.g * dot(v_uv, n) + v_wake.b);
        vec2 tilt = n * cos(arg);
        float side = v_water.b * 3.0 - 1.0;
        float lip = 0.0;
        if(side > 1.5){
            // Small, shearing eddies under the propeller wash.
            vec2 crossFlow = vec2(-n.y, n.x);
            float crossPhase = dot(v_uv, crossFlow) * 7.0;
            tilt = n * sin(arg + 1.7 * sin(crossPhase)) + crossFlow * cos(crossPhase - arg * 0.72);
        }
        if(abs(side) > 0.5 && side < 1.5){
            // The cusp is the envelope of the freely travelling groups.
            // Its outward normal is rotated a further 35 degrees from n.
            vec2 outward = n * 0.816497 + vec2(-n.y, n.x) * (side * 0.577350);
            float d = dot(v_uv, outward) - 0.15;
            float flank = d * 9.0 * (1.0 - smoothstep(0.0, 0.37, abs(d)));
            tilt = tilt * (1.0 - smoothstep(0.04, 0.65, d)) - outward * flank;
            lip = (1.0 - smoothstep(0.0, 0.15, abs(d))) * (0.52 + 0.32 * sin(arg));
        }
        float envelope = v_wake.r * edge * edge;
        gl_FragColor = (max(vec4(tilt.x, -tilt.x, tilt.y, -tilt.y), vec4(0.0)) + lip) * envelope;
        return;
    }
    if(u_mode == 3){
        float r = max(0.0, 1.0 - dot(v_uv, v_uv));
        gl_FragColor = vec4(vec3(1.0), 0.18 * v_wake.r * r * r * r);
        return;
    }
    float bank = (v_wake.g * 2.0 - 1.0) * clamp(3.0 * v_uv.x, -1.0, 1.0);
    float y = v_uv.y, x = abs(v_uv.x) * (1.0 + 0.085 * bank);
    float life = (v_wake.b * 1.5) * v_wake.r * (1.0 - smoothstep(1.12, 1.66, y)) * (1.0 - 0.27 * bank);
    float d = max(0.0, y - 0.38);
    float blade = 1.50 * sqrt(max(0.0, y + 0.021));
    float lip = x - min(blade, 0.93 + 0.53 * d);
    float bow = 1.0 - smoothstep(0.12, 0.81, y);
    float crest = rim(lip, 0.082 + 0.044 * d) * (0.37 + 0.31 * bow);
    float echo = rim(lip + 0.165, 0.043) * smoothstep(0.38, 0.72, y) * 0.26;
    // The outward slope turns forward at the bow. Only the face away from the sun is dark.
    vec2 outward = normalize(vec2(sign(v_uv.x), mix(0.14, 0.48, bow)));
    float facing = dot(outward, v_sun);
    float shadow = rim(abs(lip) - 0.095, 0.133 + 0.04 * d) * 0.15 * max(0.0, -sign(lip) * facing);
    if(u_mode == 1){
        float power = life * smoothstep(-0.014, 0.059, y);
        // The travelling crest must span at least two solver cells. Its
        // shoulders carry a wave after the hull stops supplying pressure.
        float width = max(0.17, 1.90 * v_water.g);
        float outer = filteredRim(lip, width + 0.05 * d);
        float bowWave = outer * (0.48 + 0.46 * bow) * power;
        float aft = smoothstep(0.48, 0.9, y);
        float stern = filteredRim(x - (0.62 + 0.29 * d), width + 0.04 * d) * aft * power;
        // Aft of the propellers the displaced water closes over the wake.
        // At a fixed point the two shoulders approach the centre as the
        // ship passes. Both then travel freely in the same height field.
        float lane = max(0.0, 0.85 - 1.22 * max(0.0, y - 0.76));
        float inward = filteredRim(x - lane, width + 0.04 * d) * power
            * smoothstep(0.62, 0.92, y) * (1.0 - smoothstep(1.40, 1.67, y));
        // A steady translating footprint. Outgoing gravity waves retain
        // their own momentum after leaving the shoulders.
        float contact = 1.0 - 0.40 * smoothstep(0.46, 1.18, y);
        gl_FragColor = vec4(1.82 * bowWave * contact + 0.16 * stern + 0.58 * inward,
            1.15 * stern, 0.0, 0.0);
        return;
    }
    float value = crest * (1.0 + 0.10 * facing) + echo - shadow;
    vec3 color = value > 0.0 ? mix(v_water, vec3(1.0), 0.54) : v_water * 0.30;
    gl_FragColor = vec4(color, clamp(abs(value) * life * smoothstep(-0.014, 0.059, y), 0.0, 1.0));
}
