uniform mat4 u_projTrans;
uniform vec4 u_disc;
uniform vec4 u_grid;
attribute vec4 a_position;
attribute vec4 a_color;
attribute vec4 a_mix_color;
attribute vec2 a_texCoord0;
varying lowp vec4 v_color;
varying lowp vec4 v_mix_color;
varying vec2 v_uv;
varying vec2 v_local;
varying vec2 v_tile;

void main(){
    gl_Position = u_projTrans * a_position;
    v_uv = a_texCoord0;
    v_color = a_color;
    v_mix_color = a_mix_color;
    v_color.a *= 255.0 / 254.0;
    v_mix_color.a *= 255.0 / 254.0;
    v_local = (a_texCoord0 - u_disc.xy) * u_disc.zw - 0.5;
    v_tile = a_position.xy * u_grid.z - u_grid.xy;
}
