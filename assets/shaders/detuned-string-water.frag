#define HIGHP
uniform int u_mode;
varying vec3 v_wake;
varying vec3 v_water;
varying vec2 v_uv;
varying vec2 v_sun;

float rim(float x, float width){
    return 1.0 - smoothstep(0.0, width, abs(x));
}

// R/G drive the bow and stern. B records a one-tick impact. In the
// unanimated fallback, draw this same ribbon directly in the liquid colour.
void main(){
    if(u_mode == 2){
        float edge = max(0.0, 1.0 - dot(v_uv, v_uv));
        gl_FragColor = vec4(0.0, 0.0, edge * edge * v_wake.r, 0.0);
        return;
    }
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
    if(u_mode == 1){
        float power = life * smoothstep(-0.014, 0.059, y);
        float outer = rim(lip, 0.13 + 0.05 * d);
        float bowWave = outer * (0.48 + 0.46 * bow) * power;
        float aft = smoothstep(0.48, 0.9, y);
        float stern = rim(x - (0.62 + 0.29 * d), 0.14 + 0.04 * d) * aft * power;
        if(v_water.r > 0.5){
            // At rest the V becomes a single displacement in the same field
            // as impacts. Broaden its crest so it survives grid diffusion.
            float front = rim(lip, 0.28 + 0.06 * d) * (0.31 + 0.46 * bow);
            float trail = rim(x - (0.62 + 0.29 * d), 0.28 + 0.06 * d) * 0.45 * aft;
            gl_FragColor = vec4(0.0, 0.0, max(front, trail) * power, 0.0);
        }else{
            gl_FragColor = vec4(bowWave + 0.38 * stern, 0.76 * stern + 0.32 * aft * outer * power, 0.0, 0.0);
        }
        return;
    }
    float value = crest * (1.0 + 0.10 * facing) + echo - shadow;
    vec3 color = value > 0.0 ? mix(v_water, vec3(1.0), 0.54) : v_water * 0.30;
    gl_FragColor = vec4(color, clamp(abs(value) * life * smoothstep(-0.014, 0.059, y), 0.0, 1.0));
}
