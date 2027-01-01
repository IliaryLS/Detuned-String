uniform sampler2D u_height;
uniform sampler2D u_source;
uniform vec4 u_area;
uniform vec2 u_cell;

float waveHeight(vec2 uv){
    vec2 h = texture2D(u_height, uv).rg;
    return (h.x * 256.0 + h.y) * (255.0 / 32768.0) - 1.0;
}

// Returned values are world-space refraction, relative brightness, and
// curvature for breaking up a reflection at this same surface point.
vec4 waveField(vec2 pos, vec3 incident){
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
    vec2 offset = clamp(-17.0 * slope, -1.45, 1.45);
    vec2 bank = uv + offset * u_area.zw;
    if(texture2D(u_source, bank).a < source.a * 0.88) offset = vec2(0.0);
    float light = clamp(dot(slope, incident.xy) * 5.6, -0.16 * incident.z, 0.33 * incident.z);
    // Light follows the moving surface, never the pressure stencil. The
    // shoulder keeps a travelling crest legible as its energy dissipates.
    float rise = max(0.0, centre - 0.0012);
    float crest = 0.39 * rise / (0.017 + rise) + clamp(centre * 3.0, -0.055, 0.0);
    return vec4(offset, clamp(light + crest * incident.z, -0.22 * incident.z, 0.48 * incident.z), curvature);
}
