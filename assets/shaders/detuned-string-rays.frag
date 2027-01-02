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
uniform sampler2D u_terrain;
uniform vec4 u_terrainGrid;
uniform vec2 u_rayFlags;

vec4 blocker(vec2 p){
    vec2 uv = p * u_grid.w;
    if(min(uv.x, uv.y) < 0.0 || max(uv.x, uv.y) >= 1.0) return vec4(0.0);
    return texture2D(u_mask, uv);
}

vec4 terrainCell(vec2 cell){
    vec2 uv = (cell + u_terrainGrid.xy + 0.5) * u_terrainGrid.zw;
    if(min(uv.x, uv.y) < 0.0 || max(uv.x, uv.y) >= 1.0) return vec4(1.0, 0.0, 0.0, 0.0);
    return texture2D(u_terrain, uv);
}

float terrainRoof(vec2 pos){
    if(u_rayFlags.x < 0.5) return 0.0;
    return terrainCell(floor(pos)).a * 2.55;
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

float surfaceRoof(vec2 pos){
    return max(roof(pos), terrainRoof(pos));
}

#ifdef BAKE
vec3 evalTerrainSpan(float runEnter, float runExit, float runTop, float start, float dist){
    float t0 = max(runEnter, start);
    float t1 = min(runExit, dist - 0.28);
    if(t1 <= t0) return vec3(0.0);
    float chord = smoothstep(0.0, 0.18, runExit - runEnter);
    float rim = smoothstep(0.28, 1.12, dist - t0);
    vec2 z = vec2(120.0, 205.0) * (4.0 / 255.0) * (t0 / dist);
    vec2 shade = smoothstep(vec2(-0.09), vec2(0.09), runTop - z);
    return chord * rim * vec3(1.0, shade);
}
#else
float evalTerrainSpan(float runEnter, float runExit, float runTop, float start, float dist, float receiver){
    float t0 = max(runEnter, start);
    float t1 = min(runExit, dist - 0.28);
    if(t1 <= t0) return 0.0;
    float chord = smoothstep(0.0, 0.18, runExit - runEnter);
    if(v_height <= 0.0 && receiver <= 0.0){
        return chord * smoothstep(0.28, 1.12, dist - t0);
    }
    if(receiver >= v_height - 0.0001){
        float z0 = mix(v_height, receiver, t0 / dist);
        return chord * smoothstep(0.28, 1.12, dist - t0) * smoothstep(-0.09, 0.09, runTop - z0);
    }
    // Elevated light descending onto a lower surface: analytically solve where
    // the ray crosses the terrain roof height inside [t0, t1] so zero stepping rings appear.
    float tFull = dist * (v_height - (runTop - 0.09)) / (v_height - receiver);
    float tEval = clamp(tFull, t0, t1);
    float zEval = mix(v_height, receiver, tEval / dist);
    return chord * smoothstep(0.28, 1.12, dist - tEval) * smoothstep(-0.09, 0.09, runTop - zEval);
}

float buildingSample(vec2 source, vec2 ray, float t, float dist, float receiver){
    vec2 pos = source + ray * t;
    vec4 tile = blocker(pos);
    if(tile.a < 0.01) return 0.0;
    float coverage = smoothstep(0.0, 1.0, tile.a) * smoothstep(0.28, 1.12, dist - t);
    if(v_height > 0.0 || receiver > 0.0){
        float z = mix(v_height, receiver, t / dist);
        float top = roof(pos);
        coverage *= smoothstep(-0.09, 0.09, top - z);
    }
    return coverage;
}
#endif

// Trace static natural terrain with exact 2D SDF sphere-tracing + DDA, then
// dynamic buildings with tight near-field marching and analytical roof-crossing.
#ifdef BAKE
vec3 shadow(vec2 delta, float dist){
#else
float shadow(vec2 delta, float dist, float air){
#endif
    vec2 source = v_tile + delta;
    vec2 ray = -delta / dist;
    float start = exitDistance(source, ray);
    float tMax = dist - 0.28;
#ifdef BAKE
    vec3 blocked = vec3(0.0);
#else
    float receiver = air;
    if(v_height > 0.0){
        float localRoof = max(roof(v_tile) * blocker(v_tile).a, terrainRoof(v_tile));
        receiver = max(air, localRoof * smoothstep(0.0, 0.8, v_height));
        // A light clear of the roof can cast past the footprint beneath it.
        if(start < 1000.0 && v_height > surfaceRoof(source)) start = 0.0;
    }
    float blocked = 0.0;
#endif
    if(u_rayFlags.x > 0.5 && start < tMax){
        float tCur = start;
        float srcTerrain = terrainRoof(source);
#ifdef BAKE
        if(srcTerrain > 0.0){
#else
        if(srcTerrain > 0.0 && v_height <= srcTerrain){
#endif
            vec2 c0 = floor(source);
            vec2 edge0 = mix(source - c0, (c0 + 1.0) - source, step(vec2(0.0), ray));
            vec2 ex0 = edge0 / max(abs(ray), vec2(0.00001));
            tCur = max(tCur, min(ex0.x, ex0.y) + 0.15);
        }
        vec2 invAbsRay = 1.0 / max(abs(ray), vec2(0.00001));
        vec2 stepSign = step(vec2(0.0), ray);
        bool inWall = false;
        float runEnter = 0.0, runExit = 0.0, runTop = 0.0;
        for(int i = 0; i < 96; i++){
            if(tCur >= tMax) break;
            vec2 pos = source + ray * tCur;
            vec2 cell = floor(pos);
            vec4 td = terrainCell(cell);
            float top = td.a * 2.55;
            if(top > 0.0){
                vec2 edge = mix(pos - cell, (cell + 1.0) - pos, stepSign);
                vec2 dt = edge * invAbsRay;
                float tNext = tCur + max(0.0005, min(dt.x, dt.y));
                if(!inWall){
                    inWall = true;
                    runEnter = tCur;
                    runExit = tNext;
                    runTop = top;
                }else if(abs(top - runTop) < 0.02){
                    runExit = tNext;
                }else{
#ifdef BAKE
                    blocked = max(blocked, evalTerrainSpan(runEnter, runExit, runTop, start, dist));
                    if(min(blocked.x, min(blocked.y, blocked.z)) >= 0.999){ inWall = false; break; }
#else
                    blocked = max(blocked, evalTerrainSpan(runEnter, runExit, runTop, start, dist, receiver));
                    if(blocked >= 0.999){ inWall = false; break; }
#endif
                    runEnter = tCur;
                    runExit = tNext;
                    runTop = top;
                }
                tCur = tNext + 0.0005;
            }else{
                if(inWall){
#ifdef BAKE
                    blocked = max(blocked, evalTerrainSpan(runEnter, runExit, runTop, start, dist));
                    if(min(blocked.x, min(blocked.y, blocked.z)) >= 0.999){ inWall = false; break; }
#else
                    blocked = max(blocked, evalTerrainSpan(runEnter, runExit, runTop, start, dist, receiver));
                    if(blocked >= 0.999){ inWall = false; break; }
#endif
                    inWall = false;
                }
                float safe = td.r * (255.0 / 4.0);
                if(safe > 0.01){
                    tCur += safe;
                }else{
                    vec2 edge = mix(pos - cell, (cell + 1.0) - pos, stepSign);
                    vec2 dt = edge * invAbsRay;
                    tCur += max(0.0005, min(dt.x, dt.y)) + 0.0005;
                }
            }
        }
        if(inWall){
#ifdef BAKE
            blocked = max(blocked, evalTerrainSpan(runEnter, runExit, runTop, start, dist));
#else
            blocked = max(blocked, evalTerrainSpan(runEnter, runExit, runTop, start, dist, receiver));
#endif
        }
    }
#ifdef BAKE
    if(u_rayFlags.y < 0.5 || min(blocked.x, min(blocked.y, blocked.z)) >= 0.999) return blocked;
#else
    if(u_rayFlags.y < 0.5 || blocked >= 0.999) return blocked;
#endif
    float stride = max(0.08, dist / 96.0);
    for(int i = 0; i < 96; i++){
        float t = start + (float(i) + 0.5) * stride;
        if(t >= tMax) break;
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
            if(v_height > receiver + 0.0001 && top > 0.0){
                float tFull = dist * (v_height - (top - 0.09)) / (v_height - receiver);
                if(tFull >= max(start, t - stride) && tFull <= min(tMax, t + stride)){
                    coverage = max(coverage, buildingSample(source, ray, tFull, dist, receiver));
                }
            }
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
