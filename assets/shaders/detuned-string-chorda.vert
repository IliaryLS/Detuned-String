attribute vec4 a_position;
attribute vec3 a_normal;
attribute vec4 a_color;
uniform mat4 u_proj;
uniform mat4 u_trans;
uniform mat4 u_inverseRing;
uniform vec3 u_primary;
uniform vec3 u_secondary;
uniform vec3 u_eye;
uniform float u_hub;
uniform float u_haze;
uniform float u_cloud;
uniform float u_alpha;
varying vec3 v_point;
varying vec2 v_direct;
varying vec4 v_color;
varying vec3 v_local;
varying vec3 v_sun;
varying vec3 v_tide;
varying float v_haze;

void main(){
    // Remove the translation before entering the orbit frame. Keep the cloud deck's altitude.
    mat3 rotation = mat3(u_inverseRing) * mat3(u_trans);
    v_point = rotation * a_position.xyz;
    vec3 n = normalize(rotation * a_normal);
    v_local = a_position.xyz;
    // Transpose the rotation to trace each star through the planet-fixed elevation map.
    v_sun = u_primary * rotation;
    v_tide = u_secondary * rotation;
    float r = length(v_local);
    vec3 up = v_point / r;
    vec2 incidence = vec2(dot(n, u_primary), dot(n, u_secondary));
    vec2 sky = vec2(dot(up, u_primary), dot(up, u_secondary));
    // A peak catches the first light before the coast. Hide a star behind the
    // planet even if a steep night-side face has its normal turned toward it.
    float dip = sqrt(max(0.0, 1.0 - 1.0 / (r * r)));
    vec2 horizon = smoothstep(vec2(-0.07), vec2(0.08), sky + dip);
    vec2 slopes = max(incidence * 1.04 + 0.12, 0.0) * horizon;
    vec2 diffuse = clamp(incidence * 0.55 + 0.45, 0.0, 1.0);
    v_direct = mix(diffuse, slopes, (1.0 - u_cloud) * smoothstep(1.0, 1.011, r));
    v_color = vec4(a_color.rgb, mix(1.0, a_color.a * u_alpha, u_cloud));
    float facing = clamp(dot(up, normalize(u_eye - v_point)), 0.0, 1.0);
    v_haze = u_haze * pow(1.0 - facing, 3.0) * exp(-15.0 * max(r - 1.0, 0.0));
    // Keep a trace of the ocean limb visible from the decks during a total eclipse.
    if(u_hub > 0.0){
        float night = 1.0 - smoothstep(0.04, 0.45, max(v_direct.x, v_direct.y));
        v_color.rgb += vec3(0.13, 0.53, 0.79) * night * (0.25 + 1.7 * pow(1.0 - facing, 3.0));
    }
    gl_Position = u_proj * u_trans * a_position;
}
