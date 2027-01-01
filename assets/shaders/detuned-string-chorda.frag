#define HIGHP
uniform sampler2D u_bands;
uniform sampler2D u_terrain;
uniform float u_longitudeScale;
uniform float u_cloud;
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
varying vec3 v_local;
varying vec3 v_sun;
varying vec3 v_tide;
varying float v_haze;

// Match the cell-centred CPU sampler, including the padded longitude seam.
vec4 terrain(vec3 p){
    float lon = dot(p.xz, p.xz) > 0.0 ? atan(p.z, p.x) : 0.0;
    vec2 uv = vec2(lon * (0.159154943 * u_longitudeScale),
                   asin(clamp(p.y, -1.0, 1.0)) * 0.318309886) + 0.5;
    return texture2D(u_terrain, uv);
}

// Match TideworldPlanetGenerator.surfaceMap. The shelf and sea stay at 1 R.
float radiusAt(float a){
    return 1.0 + max(a * 255.0 - 32.0, 0.0) * (0.11 / 223.0);
}

// Local relief only. The vertex stage handles the planet's horizon. Walk
// farther between taps as the penumbra widens, in units of planet radii.
float ridgeLight(vec3 p, vec3 ray){
    // Below the local horizon only diffuse twilight remains.
    float altitude = dot(p, ray) + sqrt(max(0.0, dot(p, p) - 1.0));
    if(altitude <= 0.0) return 1.0;
    float visibility = 1.0;
    float stepSize = 0.009;
    for(int i = 0; i < 6; i++){
        vec3 q = p + stepSize * ray;
        float r = length(q);
        if(r > 1.11) break;
        float ground = radiusAt(terrain(q / r).a);
        float clearance = (r - ground + 0.001) / stepSize;
        visibility = min(visibility, smoothstep(-0.17, 0.04, clearance));
        stepSize *= 1.85;
    }
    return 1.0 - 0.80 * (1.0 - visibility) * smoothstep(0.0, 0.07, altitude);
}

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
    vec3 albedo = v_color.rgb;
    if(u_cloud < 0.5){
        vec3 up = normalize(v_local);
        vec4 detail = terrain(up);
        albedo = mix(albedo, detail.rgb, 0.50);
        if(detail.a > 0.0){
            vec3 p = up * radiusAt(detail.a);
            vec2 cast = vec2(1.0);
            if(direct.x > 0.0) cast.x = ridgeLight(p, v_sun);
            if(direct.y > 0.0) cast.y = ridgeLight(p, v_tide);
            direct *= mix(vec2(1.0), cast, smoothstep(0.0, 32.0 / 255.0, detail.a));
        }
    }
    vec3 sun = vec3(1.06, 1.00, 0.89) * direct.x;
    vec3 tide = vec3(0.78, 1.01, 1.18) * direct.y;
    vec3 light = vec3(0.095, 0.12, 0.17) + 0.80 * mix(sun, tide, u_companion);
    vec3 haze = vec3(0.09, 0.32, 0.50) * v_haze * (0.16 + mix(direct.x, direct.y, u_companion));
    gl_FragColor = vec4(albedo * light + haze, v_color.a);
}
