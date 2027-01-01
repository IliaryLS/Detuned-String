#define HIGHP
uniform sampler2D u_texture;
uniform sampler2D u_mask;
uniform vec4 u_grid;
varying lowp vec4 v_color;
varying lowp vec4 v_mix_color;
varying vec2 v_uv;
varying vec2 v_local;
varying vec2 v_tile;
varying float v_height;
varying vec2 v_screen;
uniform sampler2D u_air;
uniform float u_airborne;

vec4 blocker(vec2 p){
    vec2 uv = p * u_grid.w;
    if(min(uv.x, uv.y) < 0.0 || max(uv.x, uv.y) >= 1.0) return vec4(0.0);
    return texture2D(u_mask, uv);
}

// Sample ownership at the tile centre, away from bilinear boundaries.
// Exit the source footprint analytically. This also works for large lamps
// with transparent pixels in the middle or a wall against their edge.
float exitDistance(vec2 source, vec2 ray){
    vec2 cell = floor(source);
    vec3 box = floor(blocker(cell + 0.5).rgb * 255.0 + 0.5);
    // A lamp outside the team's vision must not project new clues into it.
    if(box.z > 254.5) return 10000.0;
    if(box.z < 0.5) return 0.0;
    if(box.z <= 16.0) box.x = mod(box.x, 16.0);
    vec2 corner = cell - box.xy;
    vec2 inside = source - corner;
    vec2 edge = mix(inside, box.z - inside, step(vec2(0.0), ray));
    vec2 t = edge / max(abs(ray), vec2(0.00001));
    return min(t.x, t.y) + 0.15;
}

// Height in tile units. Fetch the code at the cell centre, independently
// of the bilinearly filtered coverage on cut-outs and corners.
float roof(vec2 pos){
    vec3 info = floor(blocker(floor(pos) + 0.5).rgb * 255.0 + 0.5);
    if(info.z > 254.5 || info.z < 0.5) return 0.0;
    return info.z > 16.0 ? 2.0 : floor(info.x / 16.0) * 0.16;
}

// Anchor the sampling lattice to the lamp, not the receiving pixel.
// Filter coverage across silhouettes and leave a lit rim at first contact.
float shadow(vec2 delta, float dist){
    vec2 source = v_tile + delta;
    float stride = max(0.22, dist / 96.0);
    vec2 ray = -delta / dist;
    float start = exitDistance(source, ray);
    float receiver = 0.0;
    if(v_height > 0.0){
        receiver = roof(v_tile) * blocker(v_tile).a * smoothstep(0.0, 0.8, v_height);
        // A light clear of the roof can cast past the footprint beneath it.
        if(start < 1000.0 && v_height > roof(source)) start = 0.0;
    }
    if(u_airborne > 0.5) receiver = max(receiver, 4.0 * texture2D(u_air, v_screen).a);
    float blocked = 0.0;
    for(int i = 0; i < 96; i++){
        float t = start + (float(i) + 0.5) * stride;
        if(t >= dist - 0.28) break;
        vec2 pos = source + ray * t;
        vec4 tile = blocker(pos);
        if(tile.a < 0.01) continue;
        float coverage = smoothstep(0.0, 1.0, tile.a) * smoothstep(0.28, 1.12, dist - t);
        if(v_height > 0.0 || receiver > 0.0){
            float z = mix(v_height, receiver, t / dist);
            float top = roof(pos);
            // A finite light radius softens grazing hits close to the roof.
            coverage *= smoothstep(-0.09, 0.09, top - z);
        }
        blocked = max(blocked, coverage);
        if(blocked >= 0.999) break;
    }
    return blocked;
}

void main(){
    vec4 tex = texture2D(u_texture, v_uv);
    vec4 lamp = v_color * mix(tex, vec4(v_mix_color.rgb, tex.a), v_mix_color.a);
    // The stock disc has axis-aligned UVs. Recover its size in tiles
    // independent of camera zoom, light-map resolution and sprite batching.
    float diameter = abs(dFdx(v_tile.x)) / max(abs(dFdx(v_local.x)), 0.0000001);
    vec2 delta = -v_local * diameter;
    float dist = length(delta);
    if(lamp.a > 0.003 && dist > 0.6 && dot(v_local, v_local) <= 0.25){
        float blocked = shadow(delta, dist);
        // Native blending uses source alpha for RGB and MAX for alpha.
        lamp.a *= 1.0 - 0.94 * blocked;
    }
    gl_FragColor = lamp;
}
