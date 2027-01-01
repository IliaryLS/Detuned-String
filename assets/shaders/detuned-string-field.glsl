uniform sampler2D u_height;
uniform sampler2D u_source;
uniform vec4 u_area;
uniform vec2 u_cell;

float waveHeight(vec2 uv){
    vec2 h = texture2D(u_height, uv).rg;
    return (h.x * 256.0 + h.y) * (255.0 / 32768.0) - 1.0;
}

// Returned values are world-space refraction, relative brightness, and
// horizontal bend for a reflected silhouette at this same surface point.
vec4 waveField(vec2 pos){
    if(u_area.z == 0.0) return vec4(0.0);
    vec2 uv = (pos - u_area.xy) * u_area.zw;
    if(any(lessThan(uv, u_cell)) || any(greaterThan(uv, 1.0 - u_cell))) return vec4(0.0);
    vec4 source = texture2D(u_source, uv);
    if(source.a < 0.003) return vec4(0.0);
    vec2 x = vec2(u_cell.x, 0.0), y = vec2(0.0, u_cell.y);
    vec2 slope = vec2(waveHeight(uv+x) - waveHeight(uv-x), waveHeight(uv+y) - waveHeight(uv-y));
    // A sub-texel deadband prevents the last rounding bit from shimmering.
    slope = sign(slope) * max(abs(slope) - 0.00055, vec2(0.0));
    vec2 offset = clamp(-17.0 * slope, -1.45, 1.45);
    vec2 bank = uv + offset * u_area.zw;
    if(texture2D(u_source, bank).a < source.a * 0.88) offset = vec2(0.0);
    float light = clamp(dot(slope, vec2(-0.678, -0.735)) * 5.6, -0.16, 0.33);
    float crest = source.r * 0.69 - source.g * 0.14;
    return vec4(offset, clamp(light + crest, -0.22, 0.48), offset.x + 0.28 * offset.y);
}
