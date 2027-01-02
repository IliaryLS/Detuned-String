uniform mat4 u_projTrans;
attribute vec4 a_position;
attribute vec4 a_color;
attribute vec4 a_mix_color;
attribute vec2 a_texCoord0;
varying vec2 v_world;
varying vec2 v_cell;
varying float v_slot;
varying float v_gloss;
varying float v_mode;
varying float v_shore;
varying float v_gain;

void main(){
    v_world = a_position.xy;
    v_cell = a_texCoord0;
    v_slot = floor(a_color.r * 255.0 + 0.5);
    v_gloss = a_color.g;
    v_mode = a_color.b;
    v_shore = floor(a_mix_color.r * 255.0 + 0.5);
    v_gain = a_mix_color.g * 2.0;
    gl_Position = u_projTrans * a_position;
}
