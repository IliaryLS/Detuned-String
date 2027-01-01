uniform mat4 u_projTrans;
attribute vec4 a_position;
attribute vec4 a_color;
attribute vec4 a_mix_color;
attribute vec2 a_texCoord0;
varying vec4 v_edge;
varying vec4 v_region;
varying vec4 v_point;

void main(){
    v_edge = vec4(floor(a_color.rg * 255.0 + 0.5) - 2.0, a_color.b, a_color.a * 2.04);
    v_region = vec4(a_texCoord0, a_mix_color.rg / 16.0);
    v_point = vec4(a_position.xy, floor(a_mix_color.b * 255.0 + 0.5), a_color.a * (255.0 / 254.0));
    gl_Position = u_projTrans * a_position;
}
