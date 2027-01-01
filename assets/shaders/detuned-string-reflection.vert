uniform mat4 u_projTrans;
uniform int u_pass;
attribute vec4 a_position;
attribute vec4 a_color;
attribute vec4 a_mix_color;
attribute vec2 a_texCoord0;
varying vec4 v_edge;
varying vec4 v_region;
varying vec4 v_point;
varying float v_surge;

void main(){
    // Bank distances are in quarter tiles. Unit RGB carries fore/side lighting and the aircraft flag.
    v_edge = u_pass == 0 ? vec4(0.25 * floor(a_color.rg * 255.0 + 0.5) - 2.0, floor(a_color.b * 255.0 + 0.5), a_color.a * 2.04) : a_color;
    v_surge = (a_mix_color.a * 255.0 - 126.0) / 126.0;
    v_region = vec4(a_texCoord0, u_pass == 0 ? a_mix_color.rg / 16.0 : (a_mix_color.rg * 255.0 - 127.0) / 127.0);
    if(u_pass == 4){
        float diameter = dot(floor(a_mix_color.rg * 255.0 + 0.5), vec2(1.0, 1.0 / 256.0));
        v_region.z = 1.0 / diameter;
    }
    v_point = vec4(a_position.xy, floor(a_mix_color.b * 255.0 + 0.5), a_color.a * (255.0 / 254.0));
    gl_Position = u_projTrans * a_position;
}
