#define HIGHP
uniform sampler2D u_texture;
uniform int u_pass;
uniform vec3 u_gray;
uniform float u_phase;
uniform float u_slope;
varying vec4 v_edge;
varying vec4 v_region;
varying vec4 v_point;

vec4 bank(float bend, out float depth){
    float slope = u_slope + bend;
    bool west = v_edge.z > 0.5;
    float travel = west ? -v_edge.x / slope : -v_edge.y;
    float along = west ? v_edge.y + travel : v_edge.x + travel * slope;
    depth = travel / (0.91 * v_edge.w);
    if(along < 0.0 || along >= 1.0 || depth < 0.0 || depth >= 1.0) discard;
    float inset = 0.018 + 0.128 * depth;
    vec2 uv = west ? vec2(inset, along) : vec2(along, inset);
    if(v_point.z >= 2.0) uv = 1.0 - uv;
    if(mod(v_point.z, 2.0) > 0.5) uv = vec2(uv.y, 1.0 - uv.x);
    vec4 edge = texture2D(u_texture, v_region.xy + v_region.zw * vec2(uv.x, -uv.y));
    edge.rgb *= west ? 0.68 : 0.92;
    return edge;
}

void main(){
    float y = floor(v_point.y * 0.8);
    float wave = sin(y * 0.82 + u_phase) + 0.55 * sin(y * 2.11 - u_phase * 1.13 + v_point.x * 0.028);
    if(u_pass != 0){
        float mask = texture2D(u_texture, v_region.xy).a * v_point.w;
        if(u_pass == 1){
            // The destination is C*(1-a). Add dst*a/(1-a) to recover C.
            gl_FragColor = vec4(vec3(mask / (1.0 - mask)), 0.0);
        }else{
            gl_FragColor = vec4(u_gray, mask * (0.90 + 0.12 * wave));
        }
        return;
    }
    float depth;
    vec4 edge = bank(wave * 0.144, depth);
    // Keep the waterline attached. Break only the outer, fading end into wave bands.
    float bands = smoothstep(-0.94, -0.16, wave + 0.30 * sin(y * 1.56 - u_phase));
    float strength = mix(1.0, mix(0.06, 1.18, bands), smoothstep(0.18, 0.83, depth));
    float fade = 1.0 - smoothstep(0.33, 1.0, depth);
    gl_FragColor = vec4(edge.rgb, edge.a * 0.53 * fade * strength * (0.93 + 0.12 * wave));
}
