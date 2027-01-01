#define HIGHP
uniform sampler2D u_bands;
uniform vec3 u_primary;
uniform vec3 u_secondary;
uniform vec3 u_inner;
uniform vec3 u_outer;
uniform float u_companion;
uniform float u_strength;
uniform float u_edge;
varying vec3 v_point;
varying vec2 v_direct;
varying vec4 v_color;

// Intersect the ray to each star with the orbital plane. Each channel describes one tier.
float occlusion(vec3 ray){
    float daylight = dot(v_point, ray);
    if(daylight <= 0.0 || abs(ray.y) < 0.0001) return 0.0;
    float t = -v_point.y / ray.y;
    if(t <= 0.0) return 0.0;
    vec2 hit = v_point.xz + t * ray.xz;
    float r = length(hit);
    if(r < u_inner.x - u_edge || r > u_outer.z + u_edge) return 0.0;
    vec3 edge = min(vec3(r) - u_inner, u_outer - vec3(r));
    vec3 band = smoothstep(vec3(-u_edge), vec3(u_edge), edge);
    float angle = fract(atan(hit.y, hit.x) * 0.159154943);
    vec3 plates = texture2D(u_bands, vec2(angle, 0.5)).rgb;
    return dot(band, plates) * smoothstep(0.0, 0.08, daylight);
}

void main(){
    vec2 cover = vec2(occlusion(u_primary), occlusion(u_secondary)) * u_strength;
    vec2 direct = v_direct * (1.0 - cover);
    vec3 sun = vec3(1.06, 1.00, 0.89) * direct.x;
    vec3 tide = vec3(0.78, 1.01, 1.18) * direct.y;
    vec3 light = vec3(0.095, 0.12, 0.17) + 0.80 * mix(sun, tide, u_companion);
    gl_FragColor = vec4(v_color.rgb * light, v_color.a);
}
