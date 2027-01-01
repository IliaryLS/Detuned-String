uniform sampler2D u_height;
uniform sampler2D u_source;
uniform vec4 u_area;
uniform vec2 u_cell;
uniform vec2 u_wind;
uniform sampler2D u_swell;
uniform float u_radiating;

float waveHeight(vec2 uv){
    vec2 h = texture2D(u_height, uv).rg;
    return (h.x * 256.0 + h.y) * (255.0 / 32768.0) - 1.0;
}

// Returned values are world-space refraction, relative brightness, and
// curvature for breaking up a reflection at this same surface point.
vec4 rippleField(vec2 pos, vec3 incident){
    if(u_area.z == 0.0) return vec4(0.0);
    vec2 uv = (pos - u_area.xy) * u_area.zw;
    if(any(lessThan(uv, u_cell)) || any(greaterThan(uv, 1.0 - u_cell))) return vec4(0.0);
    vec4 source = texture2D(u_source, uv);
    if(source.a < 0.003) return vec4(0.0);
    // A rotated stencil averages the slope across the orthogonal direction
    // using the same four bilinear reads, including between simulation cells.
    vec2 d = 0.70 * u_cell;
    float ne = waveHeight(uv + d), sw = waveHeight(uv - d);
    float nw = waveHeight(uv + vec2(-d.x, d.y)), se = waveHeight(uv + vec2(d.x, -d.y));
    vec2 slope = vec2(ne + se - nw - sw, ne + nw - se - sw) / 1.40;
    float centre = waveHeight(uv);
    float curvature = abs(ne + nw + se + sw - 4.0 * centre);
    // A sub-texel deadband prevents the last rounding bit from shimmering.
    slope = sign(slope) * max(abs(slope) - 0.00055, vec2(0.0));
    if(u_radiating > 0.5){
        vec4 radiated = texture2D(u_swell, uv);
        slope += (radiated.rb - radiated.ga) * 0.059;
    }
    vec2 offset = clamp(-17.0 * slope, -1.45, 1.45);
    vec2 bank = uv + offset * u_area.zw;
    if(texture2D(u_source, bank).a < source.a * 0.88) offset = vec2(0.0);
    // Project both suns onto the local normal. A flat elevated patch
    // has no highlight. Only steep, breaking fronts get a soft glint.
    float facing = dot(slope, incident.xy);
    float light = 5.2 * facing;
    float crest = (0.14 * smoothstep(0.005, 0.038, length(slope))
        + 0.06 * smoothstep(0.004, 0.038, curvature)) * incident.z;
    float gain = min(1.0, incident.z);
    return vec4(offset, clamp(light + crest, -0.22 * gain, 0.48 * gain), curvature);
}

// Short wind waves cross the longer swell. Evaluate at the same world
// position and game time for the native liquid and its reflected objects.
vec4 waveField(vec2 pos, vec3 incident){
    vec4 field = rippleField(pos, incident);
    float speed = length(u_wind);
    if(speed > 0.001){
        vec2 dir = u_wind / speed;
        float along = dot(pos, dir), crosswind = dot(pos, vec2(-dir.y, dir.x));
        float a = along * 0.49 - u_time * 0.34;
        float b = crosswind * 0.14 + along * 0.13 - u_time * 0.07;
        float slope = speed * (sin(a + 0.74 * sin(b)) + 0.38 * sin(1.72 * a - b));
        field.xy -= 0.32 * slope * dir;
        field.z += 0.09 * slope * dot(dir, incident.xy);
    }
    return field;
}
