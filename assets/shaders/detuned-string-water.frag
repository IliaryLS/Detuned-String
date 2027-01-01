#define HIGHP
varying vec3 v_wake;
varying vec3 v_water;
varying vec2 v_uv;
varying vec2 v_sun;

float rim(float x, float width){
    return 1.0 - smoothstep(0.0, width, abs(x));
}

// This pass only covers a ship's swept wake. The floor keeps its vanilla shader.
void main(){
    float bank = (v_wake.g * 2.0 - 1.0) * sign(v_uv.x);
    float tail = v_wake.b * 8.0;
    float y = v_uv.y, x = abs(v_uv.x) * (1.0 + 0.085 * bank);
    float life = v_wake.r * (1.0 - smoothstep(0.46 * tail, tail, y)) * (1.0 - 0.27 * bank);
    float d = max(0.0, y - 0.38);
    float blade = 1.50 * sqrt(max(0.0, y + 0.021));
    float lip = x - min(blade, 0.93 + 0.53 * d);
    float bow = 1.0 - smoothstep(0.12, 0.81, y);
    float crest = rim(lip, 0.082 + 0.044 * d) * (0.37 + 0.31 * bow);
    float echo = rim(lip + 0.165, 0.043) * smoothstep(0.38, 0.72, y) * 0.26;
    // The outward slope turns forward at the bow. Only the face away from the sun is dark.
    vec2 outward = normalize(vec2(sign(v_uv.x), mix(0.14, 0.48, bow)));
    float facing = dot(outward, v_sun);
    float shadow = rim(abs(lip) - 0.095, 0.133 + 0.04 * d) * 0.15 * max(0.0, -sign(lip) * facing);
    float value = crest * (1.0 + 0.10 * facing) + echo - shadow;
    vec3 color = value > 0.0 ? mix(v_water, vec3(1.0), 0.54) : v_water * 0.30;
    gl_FragColor = vec4(color, clamp(abs(value) * life * smoothstep(-0.014, 0.059, y), 0.0, 1.0));
}
