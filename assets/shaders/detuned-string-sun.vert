uniform mat4 u_projTrans;
attribute vec4 a_position;
attribute vec4 a_color;
attribute vec4 a_mix_color;
attribute vec2 a_texCoord0;
varying vec4 v_near;
varying vec4 v_far;
varying vec4 v_cell;

void main(){
    v_near = a_color * 2.04;
    v_far = a_mix_color * 2.04;
    float water = step(1.5, a_texCoord0.x);
    v_cell = vec4(a_texCoord0.x - 2.0 * water, a_texCoord0.y, water, a_position.y);
    gl_Position = u_projTrans * a_position;
}
