uniform mat4 u_projTrans;
uniform int u_pass;
attribute vec4 a_position;
attribute vec4 a_color;
attribute vec4 a_mix_color;
attribute vec2 a_texCoord0;
varying vec4 v_edge;
varying vec2 v_bank;
varying vec4 v_region;
varying vec4 v_point;
varying float v_surge;
varying vec2 v_screen;

void main(){
    v_edge = a_color;
    v_bank = vec2(0.);
    if(u_pass == 0){
        vec3 data = floor(a_color.rgb * 255.0 + 0.5);
        v_bank = vec2(1.0 + floor(data.b / 16.0), dot(floor(data.rg / 32.0), vec2(1.0, 8.0)));
        v_edge = vec4(mod(data.rg, 32.0) - 2.0, mod(data.b, 16.0), a_color.a * (255.0 / 800.0));
    }
    bool frozen = u_pass == 3 || u_pass == 6 || u_pass == 7 || (u_pass == 0 && v_edge.z > 3.5);
    v_surge = (u_pass == 1 || u_pass == 9) ? floor(a_mix_color.a * 255.0 + 0.5) * 0.01
        : (frozen ? floor(a_mix_color.a * 255.0 + 0.5) * 0.5 : (a_mix_color.a * 255.0 - 126.0) / 126.0);
    v_region = vec4(a_texCoord0, u_pass == 0 ? a_mix_color.rg * (255.0 / 4096.0) : (a_mix_color.rg * 255.0 - 127.0) / 127.0);
    if(u_pass == 4 || u_pass == 7){
        float diameter = dot(floor(a_mix_color.rg * 255.0 + 0.5), vec2(1.0, 1.0 / 256.0));
        v_region.z = 1.0 / diameter;
    }
    v_point = vec4(a_position.xy, floor(a_mix_color.b * 255.0 + 0.5), a_color.a * (255.0 / 254.0));
    gl_Position = u_projTrans * a_position;
    v_screen = gl_Position.xy * 0.5 + 0.5;
}
