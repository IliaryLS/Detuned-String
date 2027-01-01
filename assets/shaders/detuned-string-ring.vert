attribute vec4 a_position;
attribute vec3 a_normal;
attribute vec4 a_color;
attribute vec4 a_emissive;
attribute vec3 a_pivot;
uniform mat4 u_proj;
uniform mat4 u_trans;
uniform vec3 u_eye;
uniform vec3 u_primary;
uniform vec3 u_secondary;
uniform float u_companion;
uniform float u_pixelScale;
uniform float u_time;
uniform float u_group;
uniform float u_restored;
uniform float u_call;
varying vec4 v_col;
varying vec4 v_detail;

mat2 turn(float angle){
    float c = cos(angle), s = sin(angle);
    return mat2(c, s, -s, c);
}

// The planet itself casts two soft-edged eclipses onto the night-side hardware.
float sunlight(vec3 p, vec3 normal, vec3 eye, vec3 ray){
    float nearSide = min(0.0, dot(p, ray));
    float visible = smoothstep(0.94, 1.05, dot(p,p) - nearSide * nearSide);
    float tilt = dot(normal, ray);
    float glint = pow(max(0.0, dot(reflect(-ray, normal), eye)), 18.0);
    return visible * (0.32 + 0.68 * max(0.0, tilt) + 0.40 * glint * smoothstep(0.0, 0.3, tilt));
}

void main(){
    vec3 p = a_position.xyz;
    vec3 n = a_normal;
    if(u_group > 0.0){
        float phase = dot(a_pivot, vec3(19.0, 41.0, 11.0));
        mat2 roll = turn(u_time * (0.16 + 0.10 * sin(phase)) + phase);
        mat2 pitch = turn(u_time * (0.07 * cos(phase)) + phase * 2.3);
        mat2 drift = turn(0.022 * sin(u_group + u_time * (0.028 + u_group * 0.009)));
        p.yz = a_pivot.yz + roll * (p.yz - a_pivot.yz);
        n.yz = roll * n.yz;
        p.xy = a_pivot.xy + pitch * (p.xy - a_pivot.xy);
        n.xy = pitch * n.xy;
        p.xz = drift * p.xz;
        n.xz = drift * n.xz;
    }
    vec3 eye = normalize(u_eye - p);
    vec3 a = sunlight(p, n, eye, u_primary) * vec3(1.08, 1.0, 0.88);
    vec3 b = sunlight(p, n, eye, u_secondary) * vec3(0.75, 0.97, 1.19);
    // Blue light from Chorda grazes inward-facing hulls, even behind the planet.
    vec3 bounce = vec3(0.05, 0.16, 0.22) * max(0.0, -dot(n, normalize(p)));
    vec3 sky = vec3(0.19, 0.23, 0.32) * (0.64 + 0.52 * abs(n.y));
    vec3 paint = a_color.rgb * (sky + bounce + mix(a, b, u_companion));
    bool offline = a_color.a < 0.75 && u_restored < 0.5;
    if(offline){
        paint = vec3(0.24, 0.28, 0.35) * (sky + bounce + mix(a, b, u_companion));
    }else if(a_emissive.a > 0.0){
        float level = a_emissive.a;
        if(a_emissive.r > a_emissive.b){
            // One sweep along the surviving arc. The far terminal answers after a brief pause.
            float a0 = fract(atan(p.z,p.x) * 0.159154943 + 0.78);
            float phase = fract(u_time / 13.0);
            float pulse = 1.0 - smoothstep(0.0, 0.055, abs(a0 - phase));
            if(level > 0.9) pulse = max(pulse, 1.0 - smoothstep(0.0, 0.025, abs(phase - 0.95)));
            level += 0.60 * pulse;
        }else{
            level *= 0.94 + 0.10 * sin(u_time * 0.9 + p.x * 3.0);
        }
        paint = mix(paint, a_emissive.rgb, min(1.0, level)) + max(0.0, level - 1.0) * 0.44;
    }
    gl_Position = u_proj * u_trans * vec4(p, 1.0);
    // The radio masts at the broken ends occupy bays 9 and 21. Let the intervening
    // wreckage catch the outgoing pulse, then a slightly slower reply from the far end.
    if(u_call >= 0.0 && !offline && p.x > 0.0 && p.z > 0.0){
        float bay = degrees(atan(p.z, p.x)) / 3.75;
        float span = smoothstep(9.0, 9.5, bay) * (1.0 - smoothstep(21.5, 22.5, bay));
        float t = clamp((bay - 9.5) / 12.0, 0.0, 1.0);
        float on = smoothstep(0.0, 0.26, u_call - 1.12 * t) * (1.0 - smoothstep(2.6, 6.0, u_call));
        float send = 1.0 - smoothstep(0.0, 0.32, abs(u_call - 0.24 - 1.12 * t));
        float reply = 1.0 - smoothstep(0.0, 0.38, abs(u_call - 1.72 - 1.52 * (1.0 - t)));
        float terminal = 1.0 - smoothstep(0.02, 0.25, min(t, 1.0 - t));
        float edge = 1.0 - abs(dot(eye, n));
        float distant = 1.0 - smoothstep(3.0, 13.0, 0.02 * u_pixelScale / max(0.01, gl_Position.w));
        float gain = 0.44 + 0.29 * edge + 0.70 * a_emissive.a + 0.23 * distant;
        vec3 signal = mix(vec3(0.19, 0.82, 1.0), vec3(0.61, 0.45, 1.0), t);
        signal *= 0.66 + 0.56 * terminal;
        signal += vec3(0.78, 0.94, 1.0) * (send + reply);
        paint += signal * (span * on * gain);
    }
    v_col = vec4(paint, 1.0);
    // Retire panel details as their projected width approaches a few pixels.
    float pixels = 0.02 * u_pixelScale * max(0.0, dot(eye, n)) / max(0.01, gl_Position.w);
    v_detail = !offline && a_emissive.a == 0.0 ? vec4(a_emissive.rgb, smoothstep(5.0, 16.0, pixels)) : vec4(0.0);
}
