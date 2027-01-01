uniform mat4 u_projTrans;
attribute vec4 a_position;
attribute vec4 a_color;
attribute vec4 a_mix_color;
attribute vec2 a_texCoord0;
varying vec3 v_wake;
varying vec3 v_water;
varying vec2 v_uv;
varying vec2 v_sun;

void main(){
    v_uv = a_texCoord0;
    v_wake = a_color.rgb;
    v_water = a_mix_color.rgb;
    v_sun = vec2(a_color.a, a_mix_color.a) * 2.0 - 1.0;
    gl_Position = u_projTrans * a_position;
}
