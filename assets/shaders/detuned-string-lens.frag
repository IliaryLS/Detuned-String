uniform sampler2D u_texture;
uniform vec4 u_source;
uniform vec4 u_crop;
uniform vec2 u_lens;
varying vec2 v_local;

void main(){
    float r2 = dot(v_local, v_local);
    if(r2 >= 1.0) discard;
    float r = sqrt(max(0.00001, r2));
    float horizon = u_lens.x;
    float collapse = u_lens.y;
    // Leave the original black octagon intact. In collapse the disk is drawn over this pass.
    float field = 1.0 - smoothstep(0.46, 1.0, r);
    float visible = smoothstep(horizon, horizon + mix(0.115, 0.036, collapse), r);
    float einstein = horizon * mix(1.18, 1.78, collapse);
    // Inverse point-lens mapping creates a second, reversed image inside the Einstein ring.
    float bend = field * einstein * einstein / max(r2, 0.001);
    // A running core is already in the source texture. Don't magnify its black centre over its rim.
    bend *= mix(smoothstep(horizon, horizon + 0.35, r), 1.0, collapse);
    float twist = bend * mix(0.35, 0.52, collapse);
    float c = cos(twist), s = sin(twist);
    vec2 ray = mat2(c, s, -s, c) * v_local * (1.0 - bend);
    vec2 samplePx = u_source.xy + ray * u_source.zw;
    // Fade to the untouched world when a deflected ray leaves the captured viewport.
    vec2 edge = min(samplePx, u_crop.zw - samplePx);
    float mask = visible * smoothstep(0.5, 3.0, min(edge.x, edge.y));
    vec2 uv = clamp(samplePx, vec2(0.5), u_crop.zw - 0.5) * u_crop.xy;
    vec3 scene = texture2D(u_texture, uv).rgb;
    // Bloom composites the disk additively. Occlude the ground before its luminous bands are drawn.
    float shadow = collapse * (1.0 - smoothstep(horizon * 0.96, horizon * 1.05, r));
    gl_FragColor = vec4(scene * (1.0 - shadow), max(shadow, mask * (1.0 - smoothstep(0.87, 1.0, r))));
}
