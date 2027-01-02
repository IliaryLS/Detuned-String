#define HIGHP
uniform sampler2D u_texture;
uniform int u_pass;
uniform float u_layerShadow;
uniform float u_shadowAlpha;
uniform float u_hasOcclusion;
uniform sampler2D u_sunOcc;
uniform vec2 u_stockShift;
uniform vec4 u_sunCast;
uniform vec2 u_shares;
uniform float u_darkness;
uniform vec4 u_lightArea;
uniform sampler2D u_lights;
uniform vec2 u_pixels;
uniform sampler2D u_lamp;
uniform vec4 u_cellRect;
uniform vec4 u_cover;
uniform vec4 u_cellScale;
uniform vec4 u_cellTint;
uniform sampler2D u_undersideShadow;
uniform vec4 u_undersideShadowRect;
uniform vec4 u_undersideShadowScale;
uniform sampler2D u_ice;
uniform vec3 u_iceGrid;
uniform float u_iceRefract;
uniform sampler2D u_stencil;
uniform vec4 u_edge;
uniform float u_tileScale;
uniform vec3 u_outline;
uniform vec4 u_icon;
uniform vec2 u_invSize;
uniform float u_time;
uniform float u_motion;
varying vec4 v_edge;
varying vec2 v_bank;
varying vec4 v_region;
varying vec4 v_point;
varying float v_surge;
varying vec2 v_screen;
// Scale only the final reflection, leaving wave travel and shadow removal alone.
const float reflectionStrength = 0.85;
// WAVE_FIELD

// Same 3x3 stencil and orientation as Floor.edge. A tile can meet
// several coasts. Combining their alpha rounds convex and concave corners.
float edgeWeight(vec2 p, vec2 dir, float bit){
    if(mod(floor((v_point.z + 0.5) / bit), 2.0) < 0.5) return 1.0;
    vec2 cell = vec2(1.0 - dir.x + p.x, 2.0 + dir.y - p.y);
    float wet = 1.0 - texture2D(u_stencil, u_edge.xy + cell * u_edge.zw).a;
    // A partially transparent last texel must still join the unwarped land shadow.
    vec2 d = max(vec2(0.0), abs(p - 0.5 - dir) - 0.5);
    float margin = u_pass == 0 ? min(0.06, v_edge.w * 0.35) : 0.30;
    return min(wet, smoothstep(0.0, margin, length(d)));
}

float waterWeight(){
    if(v_point.z < 0.5) return 1.0;
    vec2 p = fract(v_point.xy * u_tileScale + 0.5);
    float w = edgeWeight(p, vec2(1.0, 0.0), 1.0) * edgeWeight(p, vec2(1.0, 1.0), 2.0);
    w *= edgeWeight(p, vec2(0.0, 1.0), 4.0) * edgeWeight(p, vec2(-1.0, 1.0), 8.0);
    w *= edgeWeight(p, vec2(-1.0, 0.0), 16.0) * edgeWeight(p, vec2(-1.0, -1.0), 32.0);
    w *= edgeWeight(p, vec2(0.0, -1.0), 64.0) * edgeWeight(p, vec2(1.0, -1.0), 128.0);
    return w;
}

// Distance to the first opaque or hidden neighbour along the ray. A
// transparent corner of the caster itself remains part of the surface.
float bankLimit(vec2 cell, float slope, float reach){
    float mask = floor(v_bank.y + 0.5);
    if(mask < 0.5) return reach;
    float east = (1.0 - cell.x) / slope;
    float north = 1.0 - cell.y;
    if(east < north && mod(mask, 2.0) >= 1.0) reach = min(reach, east);
    if(east > north && mod(floor(mask / 2.0), 2.0) >= 1.0) reach = min(reach, north);
    if(mask >= 4.0) reach = min(reach, max(east, north));
    return reach;
}

vec4 facade(vec2 p){
    float rotation = mod(floor(v_edge.z + 0.5), 4.0);
    if(rotation >= 2.0) p = v_bank.x - p;
    if(mod(rotation, 2.0) > 0.5) p = vec2(p.y, v_bank.x - p.x);
    p = clamp(p, vec2(0.015625), vec2(v_bank.x - 0.015625));
    return texture2D(u_texture, v_region.xy + v_region.zw * vec2(p.x, -p.y));
}

// Lift runs on top of the building, while neighbouring reflections can
// enter through an exposed corner. In both cases preserve the solid roof.
float roof(vec2 world){
    vec2 p = (world - u_cover.xy) * u_cover.z;
    if(u_cover.w >= 2.0) p = -p;
    if(mod(u_cover.w, 2.0) > 0.5) p = vec2(p.y, -p.x);
    vec2 uv = 0.5 + vec2(p.x, -p.y);
    return texture2D(u_lamp, u_cellRect.xy + uv * u_cellRect.zw).a;
}

vec4 bank(float bend, float rise, out float depth){
    // One world-space ray for the whole sprite, including bevels and slots
    // that cross tile boundaries. The square only bounds the search.
    float slope = clamp(0.32 + 0.36 * bend, 0.15, 0.48);
    vec2 ray = vec2(slope, 1.0);
    vec2 cell = fract(v_point.xy * u_tileScale + 0.5);
    vec2 p = v_edge.xy + cell;
    float reach = v_edge.w;
    vec2 entry = -p / ray, exitAt = (v_bank.x - p) / ray;
    float start = max(0.0, max(entry.x, entry.y));
    float end = min(bankLimit(cell, slope, reach), min(exitAt.x, exitAt.y));
    if(start >= end) discard;
    if(u_cover.z > 0.0){
        vec2 rel = (v_point.xy - u_cover.xy) * u_tileScale;
        float halfSize = 0.5 * u_tileScale / u_cover.z;
        vec2 enter = (-halfSize - rel) / ray, leave = (halfSize - rel) / ray;
        float t0 = max(0.0, max(enter.x, enter.y));
        float t1 = min(start, min(leave.x, leave.y));
        for(int k = 0; k < 9; k++){
            float t = t0 + float(k) / 32.0;
            if(t >= t1) break;
            if(roof(v_point.xy + ray * (t / u_tileScale)) >= 0.5) discard;
        }
    }

    float travel = start;
    vec4 edge = facade(p + ray * travel);
    // Only transparent texels need a search. Anchor samples to the sprite
    // rows so a thin door frame cannot flicker or leave steps across the water.
    if(edge.a < 0.5){
        float row = floor((p.y + start) * 32.0 + 0.5) + 0.5;
        for(int k = 0; k < 9; k++){
            travel = (row + float(k)) / 32.0 - p.y;
            if(travel >= end) discard;
            edge = facade(p + ray * travel);
            if(edge.a >= 0.5) break;
        }
        if(edge.a < 0.5) discard;
    }
    depth = clamp((travel - clamp(rise * u_tileScale, -0.30 * reach, 0.30 * reach)) / reach, 0.0, 1.0);
    // Sample just inside the actual waterline for both water and ice facades.
    // Keep the first visible texel if the inset would jump over a thin lip or enter a cutout.
    float inset = 0.04 + 0.12 * depth;
    vec2 hit = p + ray * travel;
    bool west = hit.x < 0.015625;
    vec2 inner = hit + (west ? vec2(inset, 0.0) : vec2(0.0, inset));
    // Never sample across the last visible cell into fog.
    if(v_bank.y < 0.5 || all(equal(floor(hit), floor(inner)))){
        vec4 pigment = facade(inner);
        if(pigment.a >= 0.5) edge = pigment;
    }
    edge.rgb *= west ? 0.68 : 0.92;
    return edge;
}

float iconAlpha(vec2 uv){
    if(min(uv.x, uv.y) < 0.0 || max(uv.x, uv.y) >= 1.0) return 0.0;
    return texture2D(u_texture, u_icon.xy + uv * u_icon.zw).a;
}

// Soften the full silhouette in world units. Keep the stock edge at the shore
// and avoid sampling the assembled weapon silhouette.
float softMask(vec2 uv, float radius, float weight){
    float centre = iconAlpha(uv);
    vec2 d = u_invSize * radius;
    vec2 x = vec2(d.x, 0.0), y = vec2(0.0, d.y);
    float sides = iconAlpha(uv-x) + iconAlpha(uv+x) + iconAlpha(uv-y) + iconAlpha(uv+y);
    float corners = iconAlpha(uv-d) + iconAlpha(uv+d) + iconAlpha(uv+x-y) + iconAlpha(uv-x+y);
    return mix(centre, (centre + sides + corners) / 9.0, weight);
}

// The world axes rotate into the body, with V pointing down the atlas.
vec2 localShift(vec2 delta){
    return (v_region.zw * delta.x + vec2(v_region.w, -v_region.z) * delta.y) * u_invSize;
}

// Premultiply before filtering so a bright lamp cannot bleed atlas colours.
vec4 cell(vec2 p){
    vec2 q = (p - .5) * u_cellScale.xy + .5;
    if(min(q.x, q.y) < 0. || max(q.x, q.y) >= 1.) return vec4(0.);
    q = clamp(q, u_cellScale.zw, 1. - u_cellScale.zw);
    vec4 lamp = texture2D(u_lamp, u_cellRect.xy + q * u_cellRect.zw) * u_cellTint;
    return vec4(lamp.rgb * lamp.a, lamp.a);
}

// Water-computed soft underside shadow / belly AO interface for aircraft.
// Uses optional <unit>-underside-shadow texture when bound; otherwise computes
// gentle, flat belly softening directly on the water surface.
float undersideShade(vec2 p, vec2 key){
    if(u_undersideShadowRect.z > 0.0){
        vec2 q = (p - 0.5) * u_undersideShadowScale.xy + 0.5;
        if(min(q.x, q.y) < 0.0 || max(q.x, q.y) >= 1.0) return 0.0;
        q = clamp(q, u_undersideShadowScale.zw, 1.0 - u_undersideShadowScale.zw);
        vec4 s = texture2D(u_undersideShadow, u_undersideShadowRect.xy + q * u_undersideShadowRect.zw);
        float authored = s.a * (1.0 - dot(s.rgb, vec3(0.299, 0.587, 0.114)));
        float dirMod = 1.0 + clamp(-0.06 * key.x - 0.08 * clamp((p.x - 0.5) * 4.0, -1.0, 1.0) * key.y, -0.10, 0.10);
        return clamp(authored * dirMod, 0.0, 1.0);
    }

    vec2 d = u_invSize * 2.2;
    vec2 dx = vec2(d.x, 0.0), dy = vec2(0.0, d.y);
    float interior = (
        iconAlpha(p - dx) + iconAlpha(p + dx) + iconAlpha(p - dy) + iconAlpha(p + dy) +
        iconAlpha(p - d) + iconAlpha(p + d) + iconAlpha(p + dx - dy) + iconAlpha(p - dx + dy)
    ) * 0.125;
    float away = clamp(-0.08 * key.x - 0.10 * clamp((p.x - 0.5) * 4.0, -1.0, 1.0) * key.y, -0.10, 0.14);
    return clamp(interior * (0.48 + away), 0.0, 0.68);
}

// Sample the packed ice material map: R=highlight band, G=gloss, B=bandCut.
vec3 iceMaterial(){
    if(u_iceGrid.z <= 0.0 || v_surge < 0.5){
        return vec3(0.0, v_edge.z > 7.5 ? 0.54 : 0.86, 1.0);
    }
    float slot = floor(v_surge + 0.5) - 1.0;
    float col = mod(slot, u_iceGrid.x);
    float row = floor(slot * u_iceGrid.y);
    vec2 cell = clamp(fract(v_point.xy * u_tileScale + 0.5), vec2(0.015625), vec2(0.984375));
    vec2 uv = vec2((col + cell.x) * u_iceGrid.y, (row + cell.y) * u_iceGrid.z);
    return texture2D(u_ice, uv).rgb;
}

// Surface glare cuts over diffuse reflections while emissive lights punch through.
float iceGlare(vec3 mat, float emissive){
    if(mat.r <= 0.001) return 1.0;
    float cut = mix(mat.b, max(mat.b, 0.74), clamp(emissive, 0.0, 1.0));
    return mix(1.0, cut, mat.r);
}

// Keep the authored colour boundaries. Re-light the palette instead of
// treating the sprite as a height field. Only the hull supplies armour colours.
vec4 underside(vec2 p, float mask, float fade, vec2 streak, vec3 iceMat){
    bool dedicated = v_edge.b > 0.25 && v_edge.b < 0.75;
    // A wing light can sit entirely over a hole in the body sprite.
    // On dedicated undersides (B=128), solid belly armour occludes dorsal cells
    // while transparent cutouts inside the underside canvas pass live team cells.
    vec4 lamp = vec4(0.);
    if(u_cellTint.a > 0.){
        if(!dedicated || (min(p.x, p.y) >= 0.0 && max(p.x, p.y) < 1.0)){
            lamp = cell(p);
            if(dot(streak, streak) > 0.){
                vec2 d = localShift(streak);
                lamp = .40 * lamp + .20 * (cell(p - .5*d) + cell(p + .5*d))
                    + .10 * (cell(p - d) + cell(p + d));
            }
            if(dedicated){
                lamp *= clamp(1.0 - iconAlpha(p) * 1.5, 0.0, 1.0);
            }
        }
    }
    float coverage = lamp.a + mask * (1. - lamp.a);
    if(coverage < .002) return vec4(0.);

    vec2 inset = 0.5 / u_pixels;
    vec4 texel = texture2D(u_texture, u_icon.xy + clamp(p, inset, 1.0 - inset) * u_icon.zw);
    vec2 key = (v_edge.rg * 255. - 127.) / 127.;
    float wing = clamp((p.x - .5) * 4., -1., 1.);
    float glare = u_pass == 3 ? iceGlare(iceMat, lamp.a) : 1.0;
    // B=128 is a dedicated underside. Keep authored flat belly planes, apply restrained
    // 45° directional shift and water-computed soft belly shading, then composite cutout cells.
    if(dedicated){
        float belly = undersideShade(p, key);
        vec3 hull = texel.rgb * (0.97 + 0.025 * key.x + 0.045 * wing * key.y);
        vec3 bellyTint = mix(vec3(1.0), vec3(0.88, 0.92, 0.98), belly * 0.42);
        hull *= bellyTint * (1.0 - 0.16 * belly);
        vec3 surface = (hull * mask * (1. - lamp.a) + lamp.rgb) / coverage;
        return vec4(surface, coverage * fade * glare * 1.17 * reflectionStrength);
    }
    vec3 dark = vec3(110.,112.,128.) / 255.;
    vec3 base = vec3(152.,154.,164.) / 255.;
    vec3 light = vec3(176.,186.,192.) / 255.;
    // Preserve the base sprite livery on aircraft. Other units keep the steel ramp.
    float chroma = max(max(texel.r,texel.g),texel.b) - min(min(texel.r,texel.g),texel.b);
    float band = smoothstep(.50,.55,texel.g) + smoothstep(.64,.69,texel.g) - 1.;
    float paint = smoothstep(.12,.22,chroma);
    float wingFull = clamp((p.x - .5) * 8., -1., 1.);
    float value = band * (.72 + .26 * key.x) + wingFull * key.y * (.68 - .34 * abs(band));
    vec3 steel = mix(base, dark, clamp(-value, 0., 1.));
    steel = mix(steel, light, clamp(value, 0., 1.));
    float outline = 1. - smoothstep(.32,.405,texel.g);
    steel = mix(steel, vec3(74.,75.,83.) / 255., outline);
    vec3 pigment = texel.rgb * (.95 + .05 * key.x + .12 * wingFull * key.y);
    vec3 finish = mix(base, pigment, v_edge.b * texel.a);
    steel = mix(steel, finish, paint);
    if(v_edge.b > 0.75){
        float belly = undersideShade(p, key);
        vec3 bellyTint = mix(vec3(1.0), vec3(0.88, 0.92, 0.98), belly * 0.42);
        steel *= bellyTint * (1.0 - 0.16 * belly);
    }

    vec3 surface = (steel * mask * (1. - lamp.a) + lamp.rgb) / coverage;
    return vec4(surface, coverage * fade * glare * 1.17 * reflectionStrength);
}

// Transform a world-space shadow displacement to sprite UVs, including the inverted V.
float shiftedWorld(vec2 offset){
    vec2 cs = v_region.zw;
    vec2 d = vec2(dot(offset, cs), dot(offset, vec2(cs.y, -cs.x)));
    return iconAlpha(v_region.xy + d * u_invSize);
}

// Weapons, mounted parts and projectiles were composed before fading. Filter
// their premultiplied pixels together, then return straight alpha to Arc.
vec4 armament(vec2 offset, float fade, float spread){
    vec2 uv = v_region.xy + offset * u_invSize;
    vec2 d = vec2(0.0, spread) * u_invSize;
    vec4 color = texture2D(u_texture, uv);
    if(spread > 0.) color = 0.5 * color + 0.25 * (texture2D(u_texture, uv - d) + texture2D(u_texture, uv + d));
    return vec4(color.rgb / max(0.001, color.a), color.a * fade * v_point.w * reflectionStrength);
}

void reflectSurface(){
    if(u_pass == 10){
        // Composite max-accumulated airborne occlusion once using exact per-star max darkness
        // against Sunlight's terrain/building occlusion map: zero double-darkening inside wall shadows.
        vec2 airOcc = texture2D(u_texture, v_region.xy).rg;
        if(max(airOcc.x, airOcc.y) <= 0.002) discard;
        vec2 wallOcc = u_hasOcclusion > 0.5 ? texture2D(u_sunOcc, v_region.xy).rg : vec2(0.0);
        vec2 dWall = 0.40 * wallOcc;
        vec2 dAir = u_shadowAlpha * airOcc;
        float baseDark = dot(dWall, u_shares);
        float finalDark = dot(max(dWall, dAir), u_shares);
        float extra = max(0.0, finalDark - baseDark) / max(0.01, 1.0 - baseDark);
        if(extra <= 0.001) discard;
        gl_FragColor = vec4(0.0, 0.0, 0.0, extra);
        return;
    }
    if(u_pass == 8){
        // Stage 1: algebraically invert vanilla stock airborne shadow in-place.
        float mask = iconAlpha(v_region.xy) * v_point.w;
        float change = mask / max(0.001, 1.0 - mask);
        gl_FragColor = vec4(vec3(change), 0.0);
        return;
    }
    // Most of a multi-tile building is opaque. Reject it before evaluating
    // the wave field. Unit mirrors sit below the rendered roof.
    if(u_pass == 0 && min(v_edge.x, v_edge.y) > -0.5){
        vec2 p = v_edge.xy + fract(v_point.xy * u_tileScale + 0.5);
        if(facade(p).a >= 0.5) discard;
    }
    float wet = waterWeight();
    if(u_pass == 9){
        // Stage 2: accumulate Layer-projected, roof-pulled-back sun occlusion per star via GL_MAX.
        float roofMask = u_cover.z > 0.0 ? roof(v_point.xy) : (v_surge > 0.001 ? 1.0 : 0.0);
        float wetFlag = step(0.25, v_edge.b);
        float airFlag = step(0.75, v_edge.b);
        float wetArea = wet * wetFlag * (1.0 - (u_cover.z > 0.0 ? roofMask : 0.0));
        float zCast = 4.0 * v_edge.r;
        float zRecv = v_surge * roofMask;
        float drop = zCast - zRecv;
        float above = smoothstep(0.0, 0.15, drop);
        if(above <= 0.001) discard;
        float eNew = drop / 3.2;
        float sA = u_shares.x > 0.0 ? shiftedWorld(-u_sunCast.xy * eNew) : 0.0;
        float sB = u_shares.y > 0.0 ? shiftedWorld(-u_sunCast.zw * eNew) : 0.0;
        float weight = v_edge.g * above * (1.0 - wetArea * (1.0 - 0.12 * airFlag));
        gl_FragColor = vec4(sA * weight, sB * weight, 0.0, 1.0);
        return;
    }
    if(u_pass == 1){
        // Single-pass fallback (or directional shadows off): undo stock shadow and
        // apply water attenuation / non-duplicate wall occlusion.
        float roofMask = u_cover.z > 0.0 ? roof(v_point.xy) : (v_surge > 0.001 ? 1.0 : 0.0);
        float wetFlag = step(0.25, v_edge.b);
        float airFlag = step(0.75, v_edge.b);
        float wetArea = wet * wetFlag * (1.0 - (u_cover.z > 0.0 ? roofMask : 0.0));
        float mask = iconAlpha(v_region.xy) * v_point.w;
        float target = mask;
        if(u_layerShadow > 0.5){
            float zCast = 4.0 * v_edge.g;
            float zRecv = v_surge * roofMask;
            float drop = zCast - zRecv;
            float above = smoothstep(0.0, 0.15, drop);
            if(above <= 0.001){
                target = 0.0;
            }else{
                float eStock = 4.0 * v_edge.r;
                float eNew = max(0.0, drop) / 3.2;
                vec2 stockVec = u_stockShift * eStock;
                vec2 wallOcc = u_hasOcclusion > 0.5 ? texture2D(u_sunOcc, v_screen).rg : vec2(0.0);
                vec2 airOcc = vec2(
                    u_shares.x > 0.0 ? shiftedWorld(stockVec - u_sunCast.xy * eNew) : 0.0,
                    u_shares.y > 0.0 ? shiftedWorld(stockVec - u_sunCast.zw * eNew) : 0.0
                ) * above;
                vec2 dWall = 0.40 * wallOcc;
                vec2 dAir = v_point.w * airOcc;
                float baseDark = dot(dWall, u_shares);
                float finalDark = dot(max(dWall, dAir), u_shares);
                target = max(0.0, finalDark - baseDark) / max(0.01, 1.0 - baseDark);
            }
        }
        target *= 1.0 - wetArea * (1.0 - 0.12 * airFlag);
        // Destination already contains (1-mask). Correct that factor once,
        // before drawing the aircraft. Neither light duplicates the reflection.
        float change = (mask - target) / (1.0 - mask);
        gl_FragColor = vec4(vec3(max(0.0, change)), max(0.0, -change));
        return;
    }
    if(u_pass == 7){
        vec3 iceMat = iceMaterial();
        vec2 shift = vec2(-0.38, -0.38) * (iceMat.r * u_iceRefract);
        float flame = iconAlpha(.5 + (v_region.xy + shift) * v_region.z);
        float glare = iceGlare(iceMat, 1.0);
        gl_FragColor = vec4(v_edge.rgb, flame * v_point.w * wet * glare * reflectionStrength);
        return;
    }
    if(u_pass == 6){
        vec3 iceMat = iceMaterial();
        vec2 shift = vec2(-0.38, -0.38) * (iceMat.r * u_iceRefract);
        vec4 arm = armament(shift, wet, 0.);
        float hi = max(arm.r, max(arm.g, arm.b));
        float lo = min(arm.r, min(arm.g, arm.b));
        float glow = smoothstep(0.76, 0.94, hi) * max(smoothstep(0.35, 0.65, hi - lo), smoothstep(0.86, 0.96, lo));
        arm.a *= iceGlare(iceMat, glow);
        gl_FragColor = arm;
        return;
    }
    if(u_pass == 3){
        // Crisp 1:1 silhouette with highlight-band cut-over and optional diagonal crystal refraction.
        vec3 iceMat = iceMaterial();
        vec2 uv = v_region.xy + localShift(vec2(-0.38, -0.38) * (iceMat.r * u_iceRefract));
        float mask = iconAlpha(uv);
        gl_FragColor = underside(uv, mask, wet * v_point.w, vec2(0.), iceMat);
        return;
    }
    if(u_pass == 0 && v_edge.z > 3.5){
        float distance;
        vec3 iceMat = iceMaterial();
        // Reflect the real building facade on ice, with highlight-band cut-over and optional micro-refraction.
        vec4 edge = bank(0.28 * iceMat.r * u_iceRefract, 0.0, distance);
        float fade = 1.0 - smoothstep(0.45, 1.0, distance);
        float glare = iceGlare(iceMat, 0.0);
        gl_FragColor = vec4(edge.rgb, reflectionStrength * iceMat.g * glare * wet * edge.a * fade);
        return;
    }

    // Match v160.8 water.frag in world space. Local impact slopes are sampled
    // separately so they can arrive, change sign and fade with the visible ripple.
    float swell = sin(u_time / 15.0 + v_point.y / 0.75) * u_motion;
    float phase = u_time * 0.047 * u_motion;
    float y = u_pass == 0 ? v_point.y * 0.8 : floor(v_point.y * 0.8);
    float wave = sin(y * 0.82 + phase) + 0.55 * sin(y * 2.11 - phase * 1.13 + v_point.x * 0.028);
    float wash;
    vec4 field = waveField(v_point.xy, vec3(0.0), wash);
    vec2 tilt = (field.xy + vec2(1.18, 0.54) * v_surge) * wet;
    // The projected eye is fixed in map space. Facets grazing the eye catch
    // light. Fast changes of normal break up the image at a moving crest.
    vec3 n = normalize(vec3(0.46 * tilt, 1.0));
    float grazing = 1.0 - clamp(dot(n, vec3(0.0, -0.54, 0.842)), 0.0, 1.0);
    float fresnel = grazing * grazing * grazing * grazing * grazing;
    float rough = smoothstep(0.055, 1.10, length(tilt) + 7.0 * field.w * wet);
    float broken = smoothstep(0.012, 0.114, field.w * wet);
    float visibility = 1.0 + rough * (1.65 * fresnel - 0.34) - 0.22 * broken - 0.70 * wash;
    if(u_pass == 2 || u_pass == 4 || u_pass == 5){
        vec2 drift = vec2(0.20 * swell + 0.06 * wave * u_motion, 0.0) * wet
            + vec2(1.34, 1.76) * tilt;
        vec2 streak = vec2(0.48 * tilt.x, 0.76 + 0.86 * abs(tilt.y)) * rough;
        if(u_pass == 5){
            gl_FragColor = armament(drift, wet * visibility, 0.23 + 0.55 * rough);
            return;
        }
        if(u_pass == 4){
            // Both layers of the engine use the same displaced surface as the hull.
            vec2 p = .5 + (v_region.xy + drift) * v_region.z;
            float flame = iconAlpha(p);
            if(rough > 0.){
                vec2 d = streak * v_region.z;
                flame = .40 * flame + .20 * (iconAlpha(p - .5*d) + iconAlpha(p + .5*d))
                    + .10 * (iconAlpha(p - d) + iconAlpha(p + d));
            }
            gl_FragColor = vec4(v_edge.rgb, flame * v_point.w * wet * visibility * reflectionStrength);
            return;
        }
        vec2 uv = v_region.xy + localShift(drift);
        float mask = softMask(uv, 0.42 + 0.23 * rough, 0.60 + 0.18 * rough);
        gl_FragColor = underside(uv, mask, v_point.w * wet * visibility, streak, vec3(0.0, 1.0, 1.0));
        return;
    }
    float depth;
    // Bend the shared edge in world space. Both faces of a corner must
    // calculate exactly the same displacement, including its vertical part.
    float bend = (0.56 * swell + 0.15 * wave) * wet + tilt.x;
    vec4 edge = bank(0.10 * wave * wet + 0.15 * bend, tilt.y, depth);
    float fade = 1.0 - smoothstep(0.30, 1.0, depth);
    gl_FragColor = vec4(edge.rgb, reflectionStrength * wet * edge.a * fade * (0.75 + 0.08 * wave) * visibility);
}

// Native light.frag removes local light alpha from ambient darkness.
// Apply that same factor to the mirror only, never to the shadow correction.
void main(){
    reflectSurface();
    if(u_pass != 1 && u_pass < 8 && u_darkness > 0.0){
        vec2 uv = (v_point.xy - u_lightArea.xy) * u_lightArea.zw;
        float local = 0.0;
        if(u_lightArea.z > 0.0 && all(greaterThanEqual(uv, vec2(0.0))) && all(lessThan(uv, vec2(1.0)))){
            local = texture2D(u_lights, uv).a;
        }
        gl_FragColor.a *= clamp(1.0 - u_darkness + local, 0.0, 1.0);
    }
}
