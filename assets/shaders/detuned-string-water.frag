#define HIGHP

uniform sampler2D u_texture;
uniform float u_time;
uniform vec2 u_light;
varying vec2 v_world;
varying vec4 v_shore;
varying vec2 v_uv;

// One white quad per stretch of visible sea. The four packed shore heights are
// shared at tile corners. Neither a screen copy nor a second world texture is needed.
void main(){
    vec2 p = floor(v_world * 2.0) * 0.5;
    vec2 local = fract(v_world / 8.0 + 0.5);
    float shore = mix(mix(v_shore.r, v_shore.g, local.x), mix(v_shore.a, v_shore.b, local.x), local.y);
    float t = u_time;
    float sun = dot(p, u_light);
    float wind = dot(p, vec2(-u_light.y, u_light.x));
    float swell = sin(sun * 0.225 + t * 0.87 + sin(wind * 0.16 - t * 0.37));
    float chop = sin(p.x * 0.36 + p.y * 0.65 - t * 1.05) + sin(p.y * 0.91 + t * 1.34);
    float ripple = sin(p.x * 0.21 + t * 0.53 + chop * 1.35) + sin(wind * 0.49 - 0.6 * t);
    float shoal = smoothstep(0.04, 0.95, shore + 0.06 * swell + 0.035 * ripple);
    float foam = shore + 0.055 * ripple + 0.025 * chop + 0.08 * sin(t * 1.6 + wind * 0.085);
    float lace = smoothstep(0.84, 0.93, foam) * (0.65 + swell * 0.3)
        + (1.0 - smoothstep(0.012, 0.044, abs(foam - 0.74))) * smoothstep(-0.32, 0.94, swell);
    // Sunlit bands move along the same diagonal as the engine's water and unit shadows.
    // Short cross-waves split each crest into intermittent, stepped silver flecks.
    float band = sin(sun * 0.115 - wind * 0.035 - t * 0.28 + ripple * 0.32);
    float peak = sin(p.y * 2.48 + t * 1.85 + 0.72 * ripple + sin(p.x * 0.54 + t * 1.28));
    float facet = peak + 0.47 * band + 0.27 * swell + 0.11 * chop;
    float light = smoothstep(1.32, 1.79, facet);
    float silver = smoothstep(1.72, 1.91, facet);
    vec3 sea = mix(vec3(0.20, 0.70, 0.91), vec3(0.28, 0.90, 0.92), shoal);
    vec3 color = mix(sea, vec3(0.76, 0.96, 1.0), clamp(lace + light, 0.0, 1.0));
    color = mix(color, vec3(1.0, 1.0, 0.94), silver);
    float edge = 1.0 - smoothstep(0.88, 1.0, shore);
    float alpha = (0.31 * shoal + 0.045 * max(band, 0.0) + 0.43 * lace + 0.52 * light + 0.39 * silver) * edge;
    gl_FragColor = vec4(color, min(alpha, 0.94) * texture2D(u_texture, v_uv).a);
}
