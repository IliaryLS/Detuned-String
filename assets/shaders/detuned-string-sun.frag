#define HIGHP
uniform float u_slope;
uniform vec4 u_map;
uniform float u_length;
uniform sampler2D u_footprint;
varying vec3 v_profile;
uniform bool u_unit;
uniform sampler2D u_texture;
uniform vec4 u_region;
uniform vec2 u_tile;
varying float v_soft;
varying vec4 v_outer;
varying float v_corner;
varying vec4 v_near;
varying vec4 v_far;
varying vec2 v_cell;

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
float visibilityLoss(){
    vec2 s = vec2(1.0 / u_slope, 1.0);
    vec2 p = -v_cell * s;
    vec2 x = vec2(s.x, 0.0), y = vec2(0.0, 1.0);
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

// The upper storey sits inside the footprint. Sample an eight-point ring
// so narrow teeth and bevels cast only the short foundation shadow.
float upperStorey(vec2 uv, float radius){
    vec2 d = radius * u_map.zw;
    vec2 x = vec2(d.x, 0.0), y = vec2(0.0, d.y);
    float a = min(texture2D(u_footprint, uv+x).a, texture2D(u_footprint, uv-x).a);
    a = min(a, min(texture2D(u_footprint, uv+y).a, texture2D(u_footprint, uv-y).a));
    if(a <= 0.03) return 0.0;
    vec2 l = 0.7071 * d, m = vec2(l.x, -l.y);
    a = min(a, min(texture2D(u_footprint, uv+l).a, texture2D(u_footprint, uv-l).a));
    a = min(a, min(texture2D(u_footprint, uv+m).a, texture2D(u_footprint, uv-m).a));
    return smoothstep(0.03, 0.92, a);
}

// Trace both levels toward the sun. One maximum joins adjacent casters
// without darkening their shared boundaries twice.
float buildings(){
    if(v_profile.z <= 0.0) return 0.0;
    float open = 1.0 - smoothstep(0.10, 0.60, texture2D(u_footprint, v_profile.xy).a);
    if(open <= 0.0) return 0.0;
    vec2 dir = vec2(u_slope, 1.0) * u_map.zw;
    float result = 0.0;
    for(int i = 0; i < 86; i++){
        float t = (float(i) + 0.5) / 32.0;
        if(t > v_profile.z + v_soft + 0.02) break;
        vec2 uv = v_profile.xy + t * dir;
        vec4 samplePoint = texture2D(u_footprint, uv);
        if(samplePoint.a < 0.20) continue;
        float h = samplePoint.r * 2.04 * u_length;
        float base = min(0.55 * h, 0.34 * u_length);
        float local = 1.0 - smoothstep(0.0, 0.42, t);
        float edge = smoothstep(0.20, 0.87, samplePoint.a);
        float blur = 0.024 + v_soft * min(1.0, 1.24 * t);
        float low = smoothstep(t - blur, t + blur, base) * (0.83 + 0.32 * local);
        result = max(result, edge * low);
        // Skip the ring when the lower level already blocks more light.
        float high = 0.61 + 0.13 * local;
        if(t <= h + blur && edge * high > result){
            float top = upperStorey(uv, clamp(0.235 * h, 0.10, 0.32));
            top *= smoothstep(t - blur - 0.04, t + blur + 0.04, h) * high;
            result = max(result, edge * top);
        }
        if(result > 0.98) break;
    }
    return open * result;
}

// Extrude the exposed base by up to seven sprite pixels. Its depth stays
// fixed as daylight changes. The south and west faces use different greys.
vec4 plinth(float shadow){
    vec2 d = u_map.zw / 32.0;
    for(int k = 1; k <= 7; k++){
        vec2 uv = v_profile.xy + d * vec2(0.44, 1.0) * float(k);
        vec4 b = texture2D(u_footprint, uv);
        if(b.a < 0.43) continue;
        if(float(k) > b.r * 13.0) break;
        vec2 y = vec2(0.0, 1.4 * d.y), x = vec2(1.4 * d.x, 0.0);
        float south = texture2D(u_footprint, uv+y).a - texture2D(u_footprint, uv-y).a;
        float west = texture2D(u_footprint, uv+x).a - texture2D(u_footprint, uv-x).a;
        float metal = 0.28 + 0.072 * south - 0.054 * west;
        if(k == 1) metal += 0.068;
        if(k >= 6) metal -= 0.072;
        return vec4(metal * 0.92, metal * 0.95, metal + 0.052, 0.98);
    }
    return vec4(0.0, 0.0, 0.0, shadow);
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
    float shade;
    if(u_unit) shade = silhouette() * (v_near.a / 2.04);
    else shade = 0.40 * max(visibilityLoss(), buildings());
    gl_FragColor = v_profile.z > 0.0 ? plinth(shade) : vec4(0.0, 0.0, 0.0, shade);
}
