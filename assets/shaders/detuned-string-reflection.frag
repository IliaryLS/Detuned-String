#define HIGHP
uniform sampler2D u_texture;
uniform int u_pass;
uniform sampler2D u_stencil;
uniform vec4 u_edge;
uniform float u_tileScale;
uniform float u_landAlpha;
uniform vec4 u_icon;
uniform vec2 u_invSize;
uniform float u_time;
uniform float u_motion;
uniform float u_slope;
varying vec4 v_edge;
varying vec4 v_region;
varying vec4 v_point;
varying float v_surge;

// Same 3x3 stencil and orientation as Floor.edge. A tile can meet
// several coasts. Combining their alpha rounds convex and concave corners.
float edgeWeight(vec2 p, vec2 dir, float bit){
    if(mod(floor((v_point.z + 0.5) / bit), 2.0) < 0.5) return 1.0;
    vec2 cell = vec2(1.0 - dir.x + p.x, 2.0 + dir.y - p.y);
    float wet = 1.0 - texture2D(u_stencil, u_edge.xy + cell * u_edge.zw).a;
    // A partially transparent last texel must still join the unwarped land shadow.
    vec2 d = max(vec2(0.0), abs(p - 0.5 - dir) - 0.5);
    return min(wet, smoothstep(0.0, 0.30, length(d)));
}

float waterWeight(){
    if(v_point.z < 0.5) return 1.0;
    vec2 p = fract(v_point.xy * u_tileScale + 0.5);
    float w = edgeWeight(p, vec2(1.0, 0.0), 1.0) * edgeWeight(p, vec2(1.0, 1.0), 2.0);
    w *= edgeWeight(p, vec2(0.0, 1.0), 4.0) * edgeWeight(p, vec2(-1.0, 1.0), 8.0);
    w *= edgeWeight(p, vec2(-1.0, 0.0), 16.0) * edgeWeight(p, vec2(-1.0, -1.0), 32.0);
    w *= edgeWeight(p, vec2(0.0, -1.0), 64.0) * edgeWeight(p, vec2(1.0, -1.0), 128.0);
    return w;
}

vec4 bank(float bend, out float depth){
    float slope = u_slope + bend;
    bool west = v_edge.z > 3.5;
    float rotation = mod(floor(v_edge.z + 0.5), 4.0);
    float travel = west ? -v_edge.x / slope : -v_edge.y;
    float along = west ? v_edge.y + travel : v_edge.x + travel * slope;
    depth = travel / (0.91 * v_edge.w);
    if(along < 0.0 || along >= 1.0 || depth < 0.0 || depth >= 1.0) discard;
    float inset = 0.018 + 0.128 * depth;
    vec2 uv = west ? vec2(inset, along) : vec2(along, inset);
    if(rotation >= 2.0) uv = 1.0 - uv;
    if(mod(rotation, 2.0) > 0.5) uv = vec2(uv.y, 1.0 - uv.x);
    vec4 edge = texture2D(u_texture, v_region.xy + v_region.zw * vec2(uv.x, -uv.y));
    edge.rgb *= west ? 0.68 : 0.92;
    return edge;
}

void main(){
    if(u_pass == 1){
        // Undo the unwarped stock shadow at its exact original coordinates.
        float mask = texture2D(u_texture, v_region.xy).a * v_point.w;
        gl_FragColor = vec4(vec3(mask / (1.0 - mask)), 0.0);
        return;
    }

    // Match v160.8 water.frag in world space. Local impact slopes are sampled
    // separately so they can arrive, change sign and fade with the visible ripple.
    float swell = sin(u_time / 15.0 + v_point.y / 0.75) * u_motion;
    float phase = u_time * 0.047 * u_motion;
    float y = floor(v_point.y * 0.8);
    float wave = sin(y * 0.82 + phase) + 0.55 * sin(y * 2.11 - phase * 1.13 + v_point.x * 0.028);
    float wet = waterWeight();
    float bend = 0.56 * swell + 0.15 * wave + 1.18 * v_surge;
    if(u_pass == 2){
        // Convert a horizontal offset into the rotated sprite's local coordinates.
        vec2 uv = v_region.xy + v_region.zw * u_invSize * (bend * wet);
        if(min(uv.x, uv.y) < 0.0 || max(uv.x, uv.y) >= 1.0) discard;
        float mask = texture2D(u_texture, u_icon.xy + uv * u_icon.zw).a * v_point.w;
        // Interpolate the two contributions in premultiplied colour. The batch
        // expects straight alpha, so divide once after mixing.
        float reflected = 0.40 * (0.90 + 0.12 * wave) * wet;
        float alpha = u_landAlpha * (1.0 - wet) + reflected;
        gl_FragColor = vec4(v_edge.rgb * (reflected / max(alpha, 0.0001)), mask * alpha);
        return;
    }
    float depth;
    // Buildings already cast their dark directional shadow on both surfaces.
    // Fade the coloured edge over that shadow instead of darkening the coast twice.
    vec4 edge = bank((0.10 * wave + 0.15 * bend) * wet, depth);
    // Keep the waterline attached. Break only the outer, fading end into wave bands.
    float bands = smoothstep(-0.94, -0.16, wave + 0.30 * sin(y * 1.56 - phase));
    float strength = mix(1.0, mix(0.06, 1.18, bands), smoothstep(0.18, 0.83, depth));
    float fade = 1.0 - smoothstep(0.33, 1.0, depth);
    gl_FragColor = vec4(edge.rgb, wet * edge.a * 0.53 * fade * strength * (0.93 + 0.12 * wave));
}
