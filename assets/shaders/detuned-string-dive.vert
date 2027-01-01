uniform mat4 u_projTrans;
uniform vec4 u_boat;
attribute vec4 a_position;
attribute vec4 a_color;
attribute vec4 a_mix_color;
attribute vec2 a_texCoord0;
varying vec2 v_local;
varying vec2 v_uv;
varying vec4 v_color;
varying vec4 v_mix;

void main(){
    vec2 p = a_position.xy - u_boat.xy;
    vec2 f = u_boat.zw;
    v_local = vec2(dot(p, vec2(-f.y, f.x)), dot(p, f));
    v_uv = a_texCoord0;
    v_color = a_color;
    v_color.a *= 255.0 / 254.0;
    v_mix = a_mix_color;
    gl_Position = u_projTrans * a_position;
}
