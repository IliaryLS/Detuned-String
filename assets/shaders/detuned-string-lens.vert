attribute vec4 a_position;
uniform vec4 u_quad;
varying vec2 v_local;

void main(){
    v_local = a_position.xy;
    gl_Position = vec4(u_quad.xy + v_local * u_quad.zw, 0.0, 1.0);
}
