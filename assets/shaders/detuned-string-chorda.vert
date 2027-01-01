attribute vec4 a_position;
attribute vec3 a_normal;
attribute vec4 a_color;
uniform mat4 u_proj;
uniform mat4 u_trans;
uniform mat4 u_inverseRing;
uniform vec3 u_primary;
uniform vec3 u_secondary;
uniform vec3 u_hubEye;
uniform float u_cloud;
uniform float u_alpha;
varying vec3 v_point;
varying vec2 v_direct;
varying vec4 v_color;

void main(){
    // Remove the translation before entering the orbit frame. Keep the cloud deck's altitude.
    mat3 rotation = mat3(u_inverseRing) * mat3(u_trans);
    v_point = rotation * a_position.xyz;
    vec3 n = normalize(rotation * a_normal);
    v_direct = clamp(vec2(dot(n, u_primary), dot(n, u_secondary)) * 0.55 + 0.45, 0.0, 1.0);
    v_color = vec4(a_color.rgb, mix(1.0, a_color.a * u_alpha, u_cloud));
    // Keep a trace of the ocean limb visible from the decks during a total eclipse.
    if(dot(u_hubEye, u_hubEye) > 0.0){
        float facing = clamp(dot(normalize(v_point), normalize(u_hubEye - v_point)), 0.0, 1.0);
        float night = 1.0 - smoothstep(0.04, 0.45, max(v_direct.x, v_direct.y));
        v_color.rgb += vec3(0.13, 0.53, 0.79) * night * (0.25 + 1.7 * pow(1.0 - facing, 3.0));
    }
    gl_Position = u_proj * u_trans * a_position;
}
