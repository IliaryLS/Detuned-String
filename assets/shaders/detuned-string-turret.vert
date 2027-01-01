uniform mat4 u_projTrans;
attribute vec4 a_position;
attribute vec4 a_color;
attribute vec4 a_mix_color;
attribute vec2 a_texCoord0;
varying lowp vec4 v_color;
varying lowp vec4 v_mix_color;
varying vec2 v_texCoords;

void main(){
    // Drawf.shadow uses Pal.shadow (black, alpha 0.22 = packed byte 56)
    // for the entire quad. Compare before Arc expands packed alpha.
    bool shadow = a_mix_color.a == 0.0 && a_color.rgb == vec3(0.0) && abs(a_color.a * 255.0 - 56.0) < 0.5;
    gl_Position = shadow ? vec4(0.0, 0.0, 0.0, 1.0) : u_projTrans * a_position;
    v_texCoords = a_texCoord0;
    v_color = a_color;
    v_mix_color = a_mix_color;
    v_color.a *= 255.0 / 254.0;
    v_mix_color.a *= 255.0 / 254.0;
}
