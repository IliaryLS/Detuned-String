#define HIGHP
uniform sampler2D u_texture;
uniform sampler2D u_stencil;
uniform sampler2D u_ice;
uniform sampler2D u_lights;
uniform vec4 u_edge;
uniform vec3 u_iceGrid;
uniform float u_iceRefract;
uniform float u_skyStrength;
uniform vec4 u_skySpan;
uniform vec4 u_camPos;
uniform float u_darkness;
uniform vec4 u_lightArea;
varying vec2 v_world;
varying vec2 v_cell;
varying float v_slot;
varying float v_gloss;
varying float v_mode;
varying float v_shore;
varying float v_gain;

// Same 3x3 stencil and orientation as Floor.edge and detuned-string-reflection.frag
// so ice/water sky reflections never spill onto adjacent land or snow tiles.
float edgeWeight(vec2 p, vec2 dir, float bit){
    if(mod(floor((v_shore + 0.5) / bit), 2.0) < 0.5) return 1.0;
    vec2 cell = vec2(1.0 - dir.x + p.x, 2.0 + dir.y - p.y);
    float wet = 1.0 - texture2D(u_stencil, u_edge.xy + cell * u_edge.zw).a;
    vec2 d = max(vec2(0.0), abs(p - 0.5 - dir) - 0.5);
    return min(wet, smoothstep(0.0, 0.30, length(d)));
}

float waterWeight(){
    if(v_shore < 0.5) return 1.0;
    vec2 p = clamp(v_cell, vec2(0.0), vec2(1.0));
    float w = edgeWeight(p, vec2(1.0, 0.0), 1.0) * edgeWeight(p, vec2(1.0, 1.0), 2.0);
    w *= edgeWeight(p, vec2(0.0, 1.0), 4.0) * edgeWeight(p, vec2(-1.0, 1.0), 8.0);
    w *= edgeWeight(p, vec2(-1.0, 0.0), 16.0) * edgeWeight(p, vec2(-1.0, -1.0), 32.0);
    w *= edgeWeight(p, vec2(0.0, -1.0), 64.0) * edgeWeight(p, vec2(1.0, -1.0), 128.0);
    return w;
}

vec3 iceMaterial(){
    if(u_iceGrid.z <= 0.0 || v_slot < 0.5){
        return vec3(0.0, v_gloss, 1.0);
    }
    float slot = v_slot - 1.0;
    float col = mod(slot, u_iceGrid.x);
    float row = floor(slot * u_iceGrid.y);
    vec2 cell = clamp(v_cell, vec2(0.015625), vec2(0.984375));
    vec2 uv = vec2((col + cell.x) * u_iceGrid.y, (row + cell.y) * u_iceGrid.z);
    return texture2D(u_ice, uv).rgb;
}

void main(){
    float wet = waterWeight();
    if(wet <= 0.001) discard;

    vec2 screenUv = (v_world - u_camPos.xy) * u_camPos.zw;
    vec3 iceMat = vec3(0.0, v_gloss, 1.0);
    vec2 refractShift = vec2(0.0);
    if(v_mode < 0.5){
        iceMat = iceMaterial();
        refractShift = vec2(-0.0045, -0.0045) * (iceMat.r * u_iceRefract);
    }

    vec2 domeUv = clamp(vec2(0.5) + (screenUv - vec2(0.5)) * u_skySpan.xy + refractShift, vec2(0.01), vec2(0.99));
    vec3 sky = texture2D(u_texture, domeUv).rgb;

    float alpha;
    if(v_mode < 0.5){
        float spec = smoothstep(0.62, 0.98, max(sky.r, max(sky.g, sky.b)));
        float glare = iceMat.r <= 0.001 ? 1.0 : mix(1.0, mix(iceMat.b, max(iceMat.b, 0.72), spec), iceMat.r);
        alpha = clamp(0.46 * iceMat.g * glare * u_skyStrength * v_gain * wet * (0.85 + 0.35 * spec), 0.0, 0.82);
    }else{
        alpha = clamp(0.38 * u_skyStrength * v_gain * wet, 0.0, 0.70);
    }

    if(alpha <= 0.001) discard;
    gl_FragColor = vec4(sky, alpha);
}
