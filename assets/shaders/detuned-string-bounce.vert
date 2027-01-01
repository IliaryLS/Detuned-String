uniform mat4 u_projTrans;
uniform float u_tile;
attribute vec4 a_position;
attribute vec2 a_texCoord0;
attribute vec4 a_color;
varying vec2 v_uv;
varying vec2 v_pos;
varying vec4 v_face;
varying lowp vec3 v_material;

void main(){
    gl_Position = u_projTrans * vec4(a_position.xy * u_tile, 0.0, 1.0);
    v_uv = a_texCoord0;
    v_pos = a_position.xy;
    v_material = a_color.rgb;
    float code = floor(a_color.a * (255.0 / 2.0) + 0.5);
    float side = mod(code, 4.0);
    vec2 axis = mod(side, 2.0) < 0.5 ? vec2(1.0, 0.0) : vec2(0.0, 1.0);
    v_face = vec4(side < 2.0 ? axis : -axis, mod(floor(code / 4.0), 8.0), floor(code / 32.0));
}
