uniform mat4 u_projTrans;
uniform bool u_unit;
uniform int u_mode;
attribute vec4 a_position;
attribute vec4 a_color;
attribute vec4 a_mix_color;
attribute vec2 a_texCoord0;
uniform float u_length;
uniform vec4 u_map;
varying vec3 v_profile;
varying vec4 v_outer;
varying float v_corner;
varying vec4 v_near;
varying vec4 v_far;
varying vec2 v_cell;
varying float v_soft;
varying vec2 v_screen;

void main(){
    v_near = a_color * 2.04;
    v_far = a_mix_color * 2.04;
    float material = a_color.r * 4.0;
    v_cell = a_texCoord0;
    v_outer = vec4(0.0);
    v_corner = 0.0;
    v_profile = vec3(0.0);
    if(!u_unit && u_mode != 2){
        vec2 packedCell = a_texCoord0;
        if(packedCell.x < 0.0){
            float reach = mod(-packedCell.x, 32.0) * (0.064 * u_length);
            packedCell.x = floor(-packedCell.x / 32.0);
            v_profile = vec3((a_position.xy * 0.125 - u_map.xy) * u_map.zw, reach);
        }
        material = mod(floor(packedCell.x * 0.5), 8.0);
        v_cell = mod(packedCell, 2.0);
        v_near *= u_length;
        v_far *= u_length;
        // Two extra casters to the east, three to the north. The packed
        // integers fit exactly in vertex floats. Never scale a packed byte.
        vec2 h = floor(packedCell / vec2(16.0, 2.0));
        vec2 next = floor(h / 128.0);
        v_outer = mod(vec4(h.x, next.x, h.y, next.y), 128.0) * (0.016 * u_length);
        v_corner = floor(next.y / 128.0) * (0.016 * u_length);
    }
    v_soft = 0.012 + 0.058 * material;
    gl_Position = u_projTrans * a_position;
    v_screen = gl_Position.xy * 0.5 + 0.5;
}
