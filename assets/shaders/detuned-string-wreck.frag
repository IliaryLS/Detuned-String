#define HIGHP
uniform sampler2D u_texture;
uniform sampler2D u_lamp;
uniform vec4 u_region;
uniform vec4 u_cell;
uniform vec4 u_scale;
uniform vec4 u_team;
uniform float u_piece;
varying vec4 v_color;
varying vec2 v_texCoords;

void main(){
    vec4 wreck = texture2D(u_texture, v_texCoords);
    if(wreck.a < .01) discard;
    vec2 p = (v_texCoords - u_region.xy) / u_region.zw;
    // A hull without native wreck art gets two shared, pixel-stepped fractures.
    if(u_piece >= 0.){
        float x = floor(p.x * 32.) / 32.;
        float notch = floor(2.5 * sin(29. * x) + 1.5 * sin(73. * x)) / 64.;
        float cut = step(.24 + .20 * x + notch, p.y) + step(.75 - .18 * x - notch, p.y);
        if(abs(cut - u_piece) > .5) discard;
    }
    // The wreck's own alpha clips the lamp. A split cannot leave a second
    // intact set of lights hanging over the point of impact.
    if(u_team.a > 0.){
        vec2 q = (p - .5) * u_scale.xy + .5;
        if(min(q.x, q.y) >= 0. && max(q.x, q.y) < 1.){
            q = clamp(q, u_scale.zw, 1. - u_scale.zw);
            vec4 lamp = texture2D(u_lamp, u_cell.xy + q * u_cell.zw);
            wreck.rgb = mix(wreck.rgb, lamp.rgb * u_team.rgb, lamp.a);
        }
    }
    float depth = v_color.a * (255. / 254.);
    gl_FragColor = vec4(mix(wreck.rgb, v_color.rgb, .06 + .84 * depth), wreck.a * (1. - depth * depth));
}
