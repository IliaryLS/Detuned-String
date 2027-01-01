uniform mat4 u_projTrans;
uniform bool u_unit;
attribute vec4 a_position;
attribute vec4 a_color;
attribute vec4 a_mix_color;
attribute vec2 a_texCoord0;
varying vec4 v_near;
varying vec4 v_far;
varying vec2 v_cell;
varying float v_soft;

void main(){
    v_near = a_color * 2.04;
    v_far = a_mix_color * 2.04;
    float material = u_unit ? a_color.r * 4.0 : floor(a_texCoord0.x * 0.5);
    v_cell = a_texCoord0;
    if(!u_unit) v_cell.x -= material * 2.0;
    v_soft = 0.012 + 0.058 * material;
    gl_Position = u_projTrans * a_position;
}
