#define HIGHP
uniform sampler2D u_texture;
uniform vec4 u_bounds;
uniform vec2 u_step;
varying vec4 v_color;
varying vec2 v_texCoords;

float hull(vec2 p){
    if(any(lessThan(p, u_bounds.xy)) || any(greaterThanEqual(p, u_bounds.zw))) return 0.0;
    return texture2D(u_texture, p).a;
}

void main(){
    // Two texels inside the silhouette. Never read an adjacent atlas entry.
    vec2 p = v_texCoords;
    vec2 x = vec2(u_step.x, 0.0), y = vec2(0.0, u_step.y);
    float a = min(min(hull(p - x), hull(p + x)), min(hull(p - y), hull(p + y)));
    vec2 d = u_step * 0.7071, e = vec2(-d.x, d.y);
    a = min(a, min(min(hull(p - d), hull(p + d)), min(hull(p - e), hull(p + e))));
    gl_FragColor = vec4(v_color.rgb, v_color.a * hull(p) * (1.0 - a));
}
