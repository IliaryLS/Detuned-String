uniform mat4 u_projTrans;
attribute vec4 a_position;
attribute vec4 a_color;
attribute vec2 a_texCoord0;

varying vec2 v_world;
varying vec4 v_shore;
varying vec2 v_uv;

void main(){
    v_world = a_position.xy;
    v_uv = a_texCoord0;
    v_shore = a_color;
    v_shore.a = (v_shore.a * (255.0 / 254.0) - 0.5) * 2.0;
    gl_Position = u_projTrans * a_position;
}
