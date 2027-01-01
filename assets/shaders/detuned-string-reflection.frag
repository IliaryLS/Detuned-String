#define HIGHP
uniform sampler2D u_texture;
uniform int u_pass;
uniform sampler2D u_stencil;
uniform vec4 u_edge;
uniform float u_tileScale;
uniform vec3 u_outline;
uniform vec4 u_icon;
uniform vec2 u_invSize;
uniform float u_time;
uniform float u_motion;
varying vec4 v_edge;
varying vec4 v_region;
varying vec4 v_point;
varying float v_surge;
// WAVE_FIELD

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
    // Reflect towards the viewer, independently of the sun's diagonal cast.
    // A small horizontal component keeps the west face visible at a corner.
    float slope = max(0.032, 0.12 + 0.36 * bend);
    bool west = mod(floor(v_edge.z + 0.5), 8.0) >= 4.0;
    float rotation = mod(floor(v_edge.z + 0.5), 4.0);
    float travel = west ? -v_edge.x / slope : -v_edge.y;
    float along = west ? v_edge.y + travel : v_edge.x + travel * slope;
    depth = travel / min(1.95, 1.54 * v_edge.w);
    if(along < 0.0 || along >= 1.0 || depth < 0.0 || depth >= 1.0) discard;
    // Expose more of the lower facade in ice, without reflecting the roof.
    float inset = v_edge.z > 7.5 ? 0.012 + 0.32 * depth : 0.04 + 0.12 * depth;
    vec2 uv = west ? vec2(inset, along) : vec2(along, inset);
    if(rotation >= 2.0) uv = 1.0 - uv;
    if(mod(rotation, 2.0) > 0.5) uv = vec2(uv.y, 1.0 - uv.x);
    vec4 edge = texture2D(u_texture, v_region.xy + v_region.zw * vec2(uv.x, -uv.y));
    edge.rgb *= west ? 0.68 : 0.92;
    return edge;
}

float iconAlpha(vec2 uv){
    if(min(uv.x, uv.y) < 0.0 || max(uv.x, uv.y) >= 1.0) return 0.0;
    return texture2D(u_texture, u_icon.xy + uv * u_icon.zw).a;
}

// Soften the full silhouette in world units. Keep the stock edge at the shore
// and never sample weapons, lights or colours from adjacent atlas entries.
float softMask(vec2 uv, float radius, float weight){
    float centre = iconAlpha(uv);
    vec2 d = u_invSize * radius;
    vec2 x = vec2(d.x, 0.0), y = vec2(0.0, d.y);
    float sides = iconAlpha(uv-x) + iconAlpha(uv+x) + iconAlpha(uv-y) + iconAlpha(uv+y);
    float corners = iconAlpha(uv-d) + iconAlpha(uv+d) + iconAlpha(uv+x-y) + iconAlpha(uv-x+y);
    return mix(centre, (centre + sides + corners) / 9.0, weight);
}

void main(){
    float wet = waterWeight();
    if(u_pass == 1){
        // Undo the stock projection in place. Fade its removal at the actual
        // shoreline, independently of the vertical reflection's coordinates.
        float mask = iconAlpha(v_region.xy) * v_point.w;
        gl_FragColor = vec4(vec3(wet * mask / (1.0 - mask)), 0.0);
        return;
    }
    if(u_pass == 3){
        // A single sprite texel of antialiasing, no wave displacement on ice.
        float mask = softMask(v_region.xy, 0.25, 0.45);
        gl_FragColor = vec4(v_edge.rgb, mask * wet * v_point.w);
        return;
    }
    if(u_pass == 0 && v_edge.z > 7.5){
        float distance;
        vec4 face = bank(0.0, distance);
        float gloss = v_edge.z > 15.5 ? 0.38 : 0.54;
        gl_FragColor = vec4(u_outline, face.a * gloss * wet * (1.0 - smoothstep(0.69, 1.0, distance)));
        return;
    }

    // Match v160.8 water.frag in world space. Local impact slopes are sampled
    // separately so they can arrive, change sign and fade with the visible ripple.
    float swell = sin(u_time / 15.0 + v_point.y / 0.75) * u_motion;
    float phase = u_time * 0.047 * u_motion;
    float y = floor(v_point.y * 0.8);
    float wave = sin(y * 0.82 + phase) + 0.55 * sin(y * 2.11 - phase * 1.13 + v_point.x * 0.028);
    float impact = 1.18 * v_surge + waveField(v_point.xy).w;
    float bend = 0.56 * swell + 0.15 * wave + impact;
    if(u_pass == 2){
        // Convert a horizontal offset into the rotated sprite's local coordinates.
        // Calm water only softens the edge by a fraction of a world unit.
        // Actual ship waves and impacts still deflect the whole silhouette.
        float drift = 0.20 * swell + 0.06 * wave * u_motion + impact;
        vec2 uv = v_region.xy + v_region.zw * u_invSize * (drift * wet);
        float mask = softMask(uv, 0.42, 0.60);
        gl_FragColor = vec4(v_edge.rgb, mask * v_point.w * wet);
        return;
    }
    float depth;
    // Buildings already cast their dark directional shadow on both surfaces.
    // Fade the coloured edge over that shadow instead of darkening the coast twice.
    vec4 edge = bank((0.10 * wave + 0.15 * bend) * wet, depth);
    float fade = 1.0 - smoothstep(0.30, 1.0, depth);
    gl_FragColor = vec4(edge.rgb, wet * edge.a * fade * (0.75 + 0.08 * wave));
}
