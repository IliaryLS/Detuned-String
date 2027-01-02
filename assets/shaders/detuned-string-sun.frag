#define HIGHP
uniform vec4 u_rays;
uniform vec2 u_shares;
uniform vec4 u_map;
uniform float u_length;
uniform sampler2D u_footprint;
varying vec3 v_profile;
uniform bool u_unit;
uniform int u_mode;
uniform float u_hasOcclusion;
uniform sampler2D u_sunOcc;
uniform sampler2D u_texture;
uniform vec4 u_region;
uniform vec2 u_tile;
varying float v_soft;
varying vec4 v_outer;
varying float v_corner;
varying vec4 v_near;
varying vec4 v_far;
varying vec2 v_cell;
varying vec2 v_screen;

// t is vertical travel along a ray towards the sun, in tiles. A box blocks the ray
// between entry and exit, provided the ray has not yet passed over its top.
float box(vec2 entry, vec2 stepSize, float height){
    if(height <= 0.0) return 0.0;
    float t = max(entry.x, entry.y);
    vec2 leave = entry + stepSize;
    float edge = min(leave.x, leave.y) - t;
    float blur = 0.006 + v_soft * min(1.0, 1.24 * t);
    float side = smoothstep(-blur, 0.0, edge);
    float end = 1.0 - smoothstep(height - blur, height + blur, t);
    return side * end * (0.73 + 0.27 / (1.0 + 4.5 * t));
}

// One result per receiver, including at shared corners and across the coastline.
// A continuous row of equal-height casters has no internal shadow boundaries.
float visibilityLoss(vec2 ray){
    vec2 s = 1.0 / ray;
    vec2 p = -v_cell * s;
    vec2 x = vec2(s.x, 0.0), y = vec2(0.0, s.y);
    vec4 a = v_near, b = v_far;
    float result = max(box(p + x, s, a.r), box(p + y, s, a.g));
    result = max(result, box(p + s, s, a.b));
    result = max(result, box(p + x + x, s, a.a));
    result = max(result, box(p + s + x, s, b.r));
    result = max(result, box(p + y + y, s, b.g));
    result = max(result, box(p + s + y, s, b.b));
    result = max(result, box(p + s + s, s, b.a));
    if(v_corner > 0.0 || any(greaterThan(v_outer, vec4(0.0)))){
        result = max(result, box(p + s + 2.0*x, s, v_outer.r));
        result = max(result, box(p + 2.0*s + x, s, v_outer.g));
        result = max(result, box(p + s + 2.0*y, s, v_outer.b));
        result = max(result, box(p + 2.0*s + y, s, v_outer.a));
        result = max(result, box(p + 3.0*s, s, v_corner));
    }
    return result;
}

// Paired light samples share a ray and differ only in reach. Trace
// the real sprite edges. Each light sees just the strongest occluder.
vec2 castShape(vec2 dir, vec2 reach){
    vec2 result = vec2(0.0);
    float limit = v_profile.z * reach.y + v_soft + 0.074;
    for(int i = 0; i < 82; i++){
        float t = (float(i) + 0.5) / 32.0;
        if(t > limit) break;
        vec4 point = texture2D(u_footprint, v_profile.xy + t * dir);
        if(point.a < 0.20) continue;
        float h = point.r * 2.04 * u_length;
        float blur = 0.074 + v_soft * min(1.0, 1.24 * t);
        float contact = 1.0 - smoothstep(0.0, 0.42, t);
        float weight = 0.50 + 0.47 * exp(-2.1 * t) + 0.16 * contact;
        float edge = smoothstep(0.20, 0.87, point.a);
        result = max(result, weight * edge * smoothstep(t - blur, t + blur, h * reach));
        // Weight only decreases farther down the ray.
        if(result.x >= weight) break;
    }
    return result;
}

// C: average the two sides of the light around the vanilla sun axis.
// The penumbra spreads with distance, without a second contact shadow.
float buildings(vec2 ray){
    if(v_profile.z <= 0.0) return 0.0;
    // Tuck the shadow ~0.06 tiles beneath south/west opaque building rims so non-integer
    // zoom scales and bilinear footprint filtering never leave a 1px bright seam, while
    // keeping building roof interiors open for airborne shadows.
    vec2 tuck = u_map.zw * 0.062;
    float core = min(
        texture2D(u_footprint, v_profile.xy).a,
        min(
            texture2D(u_footprint, v_profile.xy - vec2(tuck.x, 0.0)).a,
            texture2D(u_footprint, v_profile.xy - vec2(0.0, tuck.y)).a
        )
    );
    float open = 1.0 - smoothstep(0.70, 0.94, core);
    if(open <= 0.0) return 0.0;
    vec2 d = ray * u_map.zw;
    vec2 side = vec2(ray.y, -ray.x) * u_map.zw * 0.116;
    vec2 middle = vec2(0.83), pair = vec2(0.76, 0.92);
    float shade = 2.0 * castShape(d, middle).x;
    // Keep the twin penumbras close to the single-sun sampling budget.
    if(u_shares.y > 0.0 || u_shares.x < 1.0){
        vec2 edges = castShape(d + side * 0.65, pair) + castShape(d - side * 0.65, pair);
        return open * (shade + edges.x + edges.y) / 6.0;
    }
    shade += castShape(d + side, middle).x + castShape(d - side, middle).x;
    vec2 wings = castShape(d + 0.5 * side, pair) + castShape(d - 0.5 * side, pair);
    return open * (shade + wings.x + wings.y) * 0.125;
}

float mask(vec2 uv){
    if(min(uv.x, uv.y) <= 0.0 || max(uv.x, uv.y) >= 1.0) return 0.0;
    return texture2D(u_texture, u_region.xy + uv * u_region.zw).a;
}

// Filter alpha only. A small weighted kernel keeps the silhouette's interior opaque.
float silhouette(){
    float centre = mask(v_cell);
    if(v_soft < 0.02) return centre;
    vec2 d = u_tile * (v_soft * 0.52);
    vec2 h = vec2(d.x, 0.0), v = vec2(0.0, d.y);
    float sides = mask(v_cell-h) + mask(v_cell+h) + mask(v_cell-v) + mask(v_cell+v);
    float corners = mask(v_cell-d) + mask(v_cell+d) + mask(v_cell+h-v) + mask(v_cell-h+v);
    return (4.0 * centre + 2.0 * sides + corners) / 16.0;
}

void main(){
    if(u_mode == 2){
        vec2 occ = texture2D(u_texture, v_cell).rg;
        float shade = 0.40 * (occ.r * u_shares.x + occ.g * u_shares.y);
        gl_FragColor = vec4(0.0, 0.0, 0.0, shade);
        return;
    }
    if(u_unit){
        float shade = silhouette() * (v_near.a / 2.04);
        if(u_hasOcclusion > 0.5){
            vec2 occ = texture2D(u_sunOcc, clamp(v_screen, 0.0, 1.0)).rg;
            float blocked = v_near.g > 0.5 ? occ.g : occ.r;
            shade *= 1.0 - clamp(blocked, 0.0, 1.0);
        }
        gl_FragColor = vec4(0.0, 0.0, 0.0, shade);
        return;
    }
    float lossA = u_shares.x > 0.0 ? max(visibilityLoss(u_rays.xy), buildings(u_rays.xy)) : 0.0;
    float lossB = u_shares.y > 0.0 ? max(visibilityLoss(u_rays.zw), buildings(u_rays.zw)) : 0.0;
    if(u_mode == 1){
        gl_FragColor = vec4(clamp(lossA, 0.0, 1.0), clamp(lossB, 0.0, 1.0), 0.0, 1.0);
        return;
    }
    float shade = 0.40 * (lossA * u_shares.x + lossB * u_shares.y);
    gl_FragColor = vec4(0.0, 0.0, 0.0, shade);
}
