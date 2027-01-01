#define HIGHP
uniform float u_slope;
uniform float u_phase;
uniform float u_cast;
varying vec4 v_near;
varying vec4 v_far;
varying vec4 v_cell;

// t is vertical travel along a ray towards the sun, in tiles. A box blocks the ray
// between entry and exit, provided the ray has not yet passed over its top.
float box(vec2 entry, vec2 stepSize, float height){
    if(height <= 0.0) return 0.0;
    float t = max(entry.x, entry.y);
    vec2 leave = entry + stepSize;
    float edge = min(leave.x, leave.y) - t;
    float blur = 0.018 + 0.068 * t;
    float side = smoothstep(-blur, 0.0, edge);
    float end = 1.0 - smoothstep(height - blur, height + blur, t);
    return side * end * (0.73 + 0.27 / (1.0 + 4.5 * t));
}

// One result per receiver, including at shared corners and across the coastline.
// A continuous row of equal-height casters has no internal shadow boundaries.
float visibilityLoss(float slope, float scale){
    vec2 s = vec2(1.0 / slope, 1.0);
    vec2 p = -v_cell.xy * s;
    vec2 x = vec2(s.x, 0.0), y = vec2(0.0, 1.0);
    vec4 a = scale * v_near, b = scale * v_far;
    float result = max(box(p + x, s, a.r), box(p + y, s, a.g));
    result = max(result, box(p + s, s, a.b));
    result = max(result, box(p + x + x, s, a.a));
    result = max(result, box(p + s + x, s, b.r));
    result = max(result, box(p + y + y, s, b.g));
    result = max(result, box(p + s + y, s, b.b));
    return max(result, box(p + s + s, s, b.a));
}

void main(){
    float shade = u_cast * 0.40 * visibilityLoss(u_slope, 1.0);
    if(v_cell.z > 0.5){
        float y = floor(v_cell.w * 0.75);
        float wave = sin(y * 0.84 + u_phase) + 0.48 * sin(y * 2.24 - u_phase);
        float reflection = visibilityLoss(u_slope + wave * 0.063, 1.10 + 0.038 * wave);
        shade += (1.0 - shade) * reflection * (0.35 - 0.17 * u_cast) * (0.90 + wave * 0.15);
    }
    gl_FragColor = vec4(0.0, 0.0, 0.0, shade);
}
