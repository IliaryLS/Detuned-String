#define HIGHP
uniform float u_slope;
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
    else shade = 0.40 * visibilityLoss();
    gl_FragColor = vec4(0.0, 0.0, 0.0, shade);
}
