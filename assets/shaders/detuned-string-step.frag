#define HIGHP
uniform sampler2D u_texture;
uniform sampler2D u_input;
uniform vec2 u_pixel;
uniform vec2 u_shift;
uniform float u_hit;
varying vec2 v_texCoords;

// Two signed 16-bit heights fit a standard RGBA8 render target.
vec2 packHeight(float h){
    float value = floor(clamp(h, -0.9999, 0.9999) * 32768.0 + 32768.5);
    return vec2(floor(value / 256.0), mod(value, 256.0)) / 255.0;
}

vec2 previous(vec2 uv){
    uv += u_shift;
    if(any(lessThan(uv, vec2(0.0))) || any(greaterThanEqual(uv, vec2(1.0)))) return vec2(0.0);
    vec4 h = texture2D(u_texture, uv);
    return (h.rb * 256.0 + h.ga) * (255.0 / 32768.0) - 1.0;
}

float wake(vec4 source){
    return source.r - 0.58 * source.g;
}

void adjacent(vec2 uv, vec2 centre, float src, float weight, inout float lap, inout float shore){
    vec4 cell = texture2D(u_input, uv);
    if(cell.a < 0.003){
        // Mirror the edge cell across a rigid bank (zero normal flow).
        // The missing neighbour contributes no flux. Lose some energy on contact.
        shore += weight;
    }else{
        vec2 delta = previous(uv) - centre;
        // Diffuse short velocity oscillations more strongly than long swells.
        lap += weight * (delta.x + 0.091 * (delta.x - delta.y) + 0.036 * (src - wake(cell)));
    }
}

void main(){
    vec2 uv = v_texCoords;
    vec4 source = texture2D(u_input, uv);
    if(source.a < 0.003){
        gl_FragColor = vec4(128.0, 0.0, 128.0, 0.0) / 255.0;
        return;
    }
    vec2 h = previous(uv);
    vec2 x = vec2(u_pixel.x, 0.0), y = vec2(0.0, u_pixel.y);
    float lap = 0.0, shore = 0.0, src = wake(source);
    // 9-point isotropic Laplacian (2/3 cardinal + 1/6 diagonal) preserves the
    // exact wave speed and straight-shore weight while removing 45° ringing.
    const float wCard = 0.6666667;
    const float wDiag = 0.1666667;
    adjacent(uv + x, h, src, wCard, lap, shore);
    adjacent(uv - x, h, src, wCard, lap, shore);
    adjacent(uv + y, h, src, wCard, lap, shore);
    adjacent(uv - y, h, src, wCard, lap, shore);
    adjacent(uv + x + y, h, src, wDiag, lap, shore);
    adjacent(uv - x + y, h, src, wDiag, lap, shore);
    adjacent(uv + x - y, h, src, wDiag, lap, shore);
    adjacent(uv - x - y, h, src, wDiag, lap, shore);
    float viscosity = clamp((source.a * 255.0 - 2.0) / 252.0, 0.0, 1.0);
    // Water (0.5) travels 1.2 world units per tick. Thick liquids
    // slow faster above that reference. Limit even the thinnest to 0.645.
    float speed = 0.645 - 0.09 * viscosity - 0.13 * max(0.0, viscosity - 0.5);
    float friction = sqrt(mix(0.986, 0.886, viscosity * viscosity));
    float v = (h.x - h.y) * friction * pow(0.81, shore) + lap * speed * speed;
    float pulse = source.b * u_hit * 0.80;
    float edge = min(min(uv.x, 1.0 - uv.x) / u_pixel.x, min(uv.y, 1.0 - uv.y) / u_pixel.y);
    float fade = 0.999 * smoothstep(0.0, 18.0, edge);
    gl_FragColor = vec4(packHeight((h.x + v + pulse) * fade), packHeight((h.x + pulse) * fade));
}
