#define HIGHP
uniform sampler2D u_texture;
uniform sampler2D u_lights;
uniform vec4 u_lightArea;
uniform float u_time;
uniform float u_tile;
uniform float u_motion;
uniform float u_detail;
uniform float u_darkness;
uniform vec3 u_sun;
varying vec2 v_uv;
varying vec2 v_pos;
varying vec4 v_face;
varying lowp vec3 v_material;

// WAVE_FIELD

// The last complete direct-light map is in the previous camera's world
// rectangle. Outside it, use only sky light until the new area is captured.
vec4 direct(vec2 p){
    vec2 uv = (p - u_lightArea.xy) * u_lightArea.zw;
    if(u_lightArea.z <= 0.0 || min(uv.x, uv.y) < 0.0 || max(uv.x, uv.y) >= 1.0) return vec4(0.0);
    return texture2D(u_lights, uv);
}

vec3 lamps(vec2 p){
    vec4 light = direct(p);
    vec3 tint = light.rgb / max(0.05, max(light.r, max(light.g, light.b)));
    return mix(vec3(1.0), tint, 0.74) * max(0.0, light.a - 0.06);
}

// Project the moving surface back onto the face. Short slopes displace
// the bands, while converging crests concentrate the returned light.
float focus(vec2 p, vec2 axis){
    if(u_motion < 0.5 || u_detail <= 0.0) return 0.0;
    float foam;
    vec4 field = waveField(p, vec3(axis, 1.0), foam);
    vec2 q = p + 1.45 * field.xy;
    float t = u_time * 0.026;
    float x = dot(q, vec2(axis.y, -axis.x)), y = dot(q, axis);
    // Curved focal lines travel along the bank. The same wave slope that
    // distorts the water bends the lines. Smooth their edges at small scales.
    float a = 0.41 * x + t + 0.81 * sin(0.17 * x - 0.26 * y - t);
    float b = 0.63 * y - 1.2 * t + 0.92 * sin(0.29 * x + t);
    float crossSea = sin(0.22 * x - 0.19 * y + 0.65 * t);
    float fold = sin(b + 0.60 * sin(a)) + 1.07 * sin(a - 0.54 * cos(b)) + 0.35 * crossSea;
    float band = 1.0 - smoothstep(0.03, 0.72, abs(fold));
    float strength = band * (0.65 + 0.35 * sin(b - a + t + crossSea));
    return u_detail * clamp(strength + field.z + 0.50 * smoothstep(0.002, 0.034, field.w) + foam, 0.0, 1.16);
}

void main(){
    vec2 axis = v_face.xy;
    vec2 local = fract(v_pos + 0.5) - 0.5;
    float d = 0.5 - dot(local, axis);
    vec2 edge = v_pos + d * axis;
    vec3 tint = v_material / max(0.28, max(v_material.r, max(v_material.g, v_material.b)));
    vec3 bounce;
    if(v_face.z < 0.5){
        vec3 incoming = lamps((edge + axis * 0.09) * u_tile);
        float facing = max(0.0, -dot(axis, u_sun.xy));
        incoming += vec3(0.18 * facing);
        float along = 0.5 + dot(local, vec2(-axis.y, axis.x));
        float taper = mod(v_face.w, 2.0) > 0.5 ? smoothstep(0.0, 0.32, along) : 1.0;
        if(v_face.w > 1.5) taper *= smoothstep(0.0, 0.32, 1.0 - along);
        bounce = incoming * mix(vec3(1.0), tint, 0.72) * 0.32 * taper * (1.0 - smoothstep(0.0, 1.0, d));
    }else{
        vec4 receiver = texture2D(u_texture, v_uv);
        float gap = mod(v_face.z - 1.0, 2.0);
        float depth = floor((v_face.z - 1.0) * 0.5);
        vec2 nearWater = (edge + axis * (gap + 0.35)) * u_tile;
        vec2 openWater = nearWater + axis * (depth * u_tile);
        vec3 incoming = mix(lamps(nearWater), lamps(openWater), 0.65) + vec3(0.35 * u_sun.z);
        vec2 water = nearWater + axis * (0.38 + 0.62 * depth) * d * u_tile;
        float reach = mix(0.62, 0.42, gap);
        float ramp = 1.0 - smoothstep(0.02, reach, d);
        float falloff = ramp * ramp * (1.0 - 0.78 * gap);
        float relief = 0.59 + 0.41 * dot(receiver.rgb, vec3(0.3, 0.6, 0.1));
        float gain = 0.16 + 1.68 * focus(water, axis);
        // This light is painted under units, before the vanilla night overlay.
        // Compensate for that overlay once, with a finite gain in deep shade.
        float transmit = clamp(1.0 - u_darkness + direct(v_pos * u_tile).a, 0.35, 1.0);
        bounce = incoming * mix(vec3(1.0), tint, 0.64) * gain * falloff * relief * receiver.a / transmit;
    }
    gl_FragColor = vec4(bounce, 1.0);
}
