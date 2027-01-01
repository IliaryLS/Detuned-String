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
varying float v_height;
varying vec2 v_screen;

void main(){
    v_local = (a_texCoord0 - u_disc.xy) * u_disc.zw - 0.5;
#ifdef BAKE
    // Keep world coordinates for the ray. Only its destination moves into the atlas.
    vec2 slot = floor(a_color.rg * 255.0 + 0.5);
    gl_Position = u_projTrans * vec4(slot + 0.5 + v_local, 0.0, 1.0);
#else
    gl_Position = u_projTrans * a_position;
#endif
    v_screen = gl_Position.xy * 0.5 + 0.5;
    v_uv = a_texCoord0;
    v_color = a_color;
    v_mix_color = a_mix_color;
    // The native circle has no mix tint. A zero-alpha tag keeps its RGB intact.
    v_height = a_mix_color.a == 0.0 && a_mix_color.b == 1.0 ? a_mix_color.r * 4.0 : 0.0;
    v_color.a *= 255.0 / 254.0;
    v_mix_color.a *= 255.0 / 254.0;
    v_tile = a_position.xy * u_grid.z - u_grid.xy;
}
