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
uniform sampler2D u_atlas;
uniform vec3 u_cache;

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
#ifdef BAKE
vec3 shadow(vec2 delta, float dist){
#else
float shadow(vec2 delta, float dist, float air){
#endif
    vec2 source = v_tile + delta;
    float stride = max(0.22, dist / 96.0);
    vec2 ray = -delta / dist;
    float start = exitDistance(source, ray);
#ifdef BAKE
    vec3 blocked = vec3(0.0);
#else
    float receiver = air;
    if(v_height > 0.0){
        receiver = max(air, roof(v_tile) * blocker(v_tile).a * smoothstep(0.0, 0.8, v_height));
        // A light clear of the roof can cast past the footprint beneath it.
        if(start < 1000.0 && v_height > roof(source)) start = 0.0;
    }
    float blocked = 0.0;
#endif
    for(int i = 0; i < 96; i++){
        float t = start + (float(i) + 0.5) * stride;
        if(t >= dist - 0.28) break;
        vec2 pos = source + ray * t;
        vec4 tile = blocker(pos);
        if(tile.a < 0.01) continue;
        float coverage = smoothstep(0.0, 1.0, tile.a) * smoothstep(0.28, 1.12, dist - t);
#ifdef BAKE
        // Arc expands the two packed alphas by 255/254 before the RGBA8 write.
        vec2 z = vec2(120.0, 205.0) * (4.0 / 255.0) * (t / dist);
        vec2 shade = smoothstep(vec2(-0.09), vec2(0.09), roof(pos) - z);
        blocked = max(blocked, coverage * vec3(1.0, shade));
        if(min(blocked.x, min(blocked.y, blocked.z)) >= 0.999) break;
#else
        if(v_height > 0.0 || receiver > 0.0){
            float z = mix(v_height, receiver, t / dist);
            float top = roof(pos);
            // A finite light radius softens grazing hits close to the roof.
            coverage *= smoothstep(-0.09, 0.09, top - z);
        }
        blocked = max(blocked, coverage);
        if(blocked >= 0.999) break;
#endif
    }
    return blocked;
}

void main(){
#ifdef BAKE
    vec2 delta = -v_local * u_cache.z;
    float dist = length(delta);
    gl_FragColor = vec4(dist > 0.6 ? shadow(delta, dist) : vec3(0.0), 1.0);
#else
    vec4 tex = texture2D(u_texture, v_uv);
    vec4 lamp = v_color * mix(tex, vec4(v_mix_color.rgb, tex.a), v_mix_color.a);
    // The stock disc has axis-aligned UVs. Recover its size in tiles
    // independent of camera zoom, light-map resolution and sprite batching.
    float diameter = abs(dFdx(v_tile.x)) / max(abs(dFdx(v_local.x)), 0.0000001);
    vec2 delta = -v_local * diameter;
    float dist = length(delta);
    // A full cached disc with only stock cruising heights never enters the
    // ray loop. Fractional sprite edges blend their adjacent receiver planes.
    if(v_mix_color.a == 0.0 && abs(v_mix_color.b - 0.25) < 0.01 && u_cache.z > 0.0){
        vec2 slot = floor(v_mix_color.rg * 255.0 + 0.5);
        vec2 uv = (slot + 0.5) * u_cache.x - delta * u_cache.y;
        vec3 hit = texture2D(u_atlas, uv).rgb;
        float a = u_airborne > 0.5 ? texture2D(u_air, v_screen).a * 255.0 : 0.0;
        float shade = mix(hit.r, hit.g, min(1.0, a / 120.0));
        shade = mix(shade, hit.b, clamp((a - 120.0) / 85.0, 0.0, 1.0));
        if(lamp.a > 0.003 && dist > 0.6 && dot(v_local, v_local) <= 0.25) lamp.a *= 1.0 - 0.94 * shade;
        gl_FragColor = lamp;
        return;
    }
    if(lamp.a > 0.003 && dist > 0.6 && dot(v_local, v_local) <= 0.25){
        float air = u_airborne > 0.5 ? texture2D(u_air, v_screen).a : 0.0;
        float blocked;
        vec3 match = 1.0 - step(vec3(0.5 / 255.0), abs(vec3(air) - vec3(0.0, 120.0, 205.0) / 255.0));
        // Intermediate elevations, moving sources and pixels beyond the padded
        // slot always trace live. Never sample the neighbouring lamp's texels.
        if(v_mix_color.a == 0.0 && abs(v_mix_color.b - 0.5) < 0.01 &&
           max(abs(delta.x), abs(delta.y)) < u_cache.z && dot(match, vec3(1.0)) > 0.5){
            vec2 slot = floor(v_mix_color.rg * 255.0 + 0.5);
            vec2 uv = (slot + 0.5) * u_cache.x - delta * u_cache.y;
            blocked = dot(texture2D(u_atlas, uv).rgb, match);
        }else{
            blocked = shadow(delta, dist, 4.0 * air);
        }
        // Native blending uses source alpha for RGB and MAX for alpha.
        lamp.a *= 1.0 - 0.94 * blocked;
    }
    gl_FragColor = lamp;
#endif
}
