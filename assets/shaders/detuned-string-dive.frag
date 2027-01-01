uniform sampler2D u_texture;
uniform vec3 u_line;
varying vec2 v_local;
varying vec2 v_uv;
varying vec4 v_color;
varying vec4 v_mix;

void main(){
    // Pixels on the far side of the moving waterline belong to the liquid pass.
    float x = floor(v_local.x * 4.0) * 0.25;
    float ripple = sin(1.3 * x + u_line.y) + 0.48 * sin(3.5 * x - u_line.y);
    float wet = v_local.y - u_line.x + 0.045 * x * x + 0.24 * ripple;
    vec4 texel = texture2D(u_texture, v_uv);
    vec3 base = mix(texel.rgb, v_mix.rgb, v_mix.a) * v_color.rgb;
    // Leave room for the liquid pass to displace the seam, but keep the
    // refracted silhouette from sticking out below the exposed end.
    if(u_line.z > 0.5){
        gl_FragColor = vec4(base, texel.a * v_color.a * smoothstep(-1.7, -0.1, wet));
        return;
    }
    vec3 lip = mix(vec3(0.38, 0.62, 0.78), vec3(0.91, 0.99, 1.0), 0.58 + 0.28 * ripple);
    float edge = smoothstep(-0.33, 0.05, wet) * (1.0 - smoothstep(0.14, 0.56, wet));
    gl_FragColor = vec4(mix(base, lip, edge), texel.a * v_color.a * (1.0 - smoothstep(0.04, 0.95, wet)));
}
