#define HIGHP
uniform sampler2D u_cosmic;
uniform sampler2D u_starfield;
uniform float u_hasStarfield;
uniform vec3 u_zenith;
uniform vec3 u_horizon;
uniform vec3 u_twilight;
uniform vec4 u_atmo;
uniform vec4 u_daylight;
uniform int u_starCount;
uniform vec4 u_starDir0;
uniform vec4 u_starDir1;
uniform vec4 u_starDir2;
uniform vec4 u_starDir3;
uniform vec4 u_starCol0;
uniform vec4 u_starCol1;
uniform vec4 u_starCol2;
uniform vec4 u_starCol3;
uniform vec4 u_starMeta0;
uniform vec4 u_starMeta1;
uniform vec4 u_starMeta2;
uniform vec4 u_starMeta3;
uniform int u_moonCount;
uniform vec4 u_moonDir0;
uniform vec4 u_moonDir1;
uniform vec4 u_moonCol0;
uniform vec4 u_moonCol1;
varying vec2 v_uv;

const float halfTan = 1.482561;

float hash21(vec2 p){
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

vec3 starLayer(vec2 sp, float scale, float threshold, float maxRadius, float intensity){
    vec2 g = sp * scale;
    vec2 cell = floor(g);
    vec2 f = fract(g);
    float h1 = hash21(cell);
    float h2 = hash21(cell + vec2(37.2, 17.9));
    float h3 = hash21(cell + vec2(91.7, 63.4));
    if(h3 < threshold) return vec3(0.0);
    vec2 center = vec2(0.18 + 0.64 * h1, 0.18 + 0.64 * h2);
    float d = length(f - center);
    float mag = (h3 - threshold) / max(0.001, 1.0 - threshold);
    float radius = mix(maxRadius * 0.48, maxRadius, mag);
    float core = smoothstep(radius, radius * 0.12, d);
    vec3 tint = mix(vec3(1.0, 0.89, 0.76), vec3(0.76, 0.88, 1.0), h1);
    return tint * (core * intensity * (0.45 + 0.55 * mag));
}

void evalStar(
    vec3 dir,
    float horizonBand,
    float atmoVis,
    float glareGlobal,
    float totalLum,
    vec4 starDir,
    vec4 starCol,
    vec4 starMeta,
    inout vec3 atmoAccum,
    inout vec3 discAccum,
    inout vec3 mieAccum
){
    if(starMeta.w <= 0.5) return;
    float sLen = length(starDir.xyz);
    if(sLen <= 0.0001) return;
    vec3 sDir = starDir.xyz / sLen;
    float lumWeight = clamp(max(0.0, starDir.w) / totalLum, 0.0, 1.0);
    float lumBoost = sqrt(max(0.04, lumWeight));
    float transmission = clamp(starCol.a, 0.0, 1.0);
    float discR = max(0.008, starMeta.x);
    float glareScl = max(0.0, starMeta.y);
    float elev = starMeta.z;

    float cosTheta = clamp(dot(dir, sDir), -1.0, 1.0);
    float ang = acos(cosTheta);

    // Directional twilight painted on this star's side of the dome when near the horizon.
    float twiElev = smoothstep(-0.22, 0.04, elev) * (1.0 - smoothstep(0.10, 0.38, elev));
    float dirHLen = length(dir.xy);
    float starHLen = length(sDir.xy);
    vec2 dirH = dirHLen > 0.001 ? dir.xy / dirHLen : vec2(0.0);
    vec2 starH = starHLen > 0.001 ? sDir.xy / starHLen : vec2(0.0);
    float azim = 0.35 + 0.65 * clamp(dot(dirH, starH) * 0.5 + 0.5, 0.0, 1.0);
    vec3 twiTint = mix(u_twilight, starCol.rgb, 0.60);
    atmoAccum += twiTint * (twiElev * azim * (0.28 + 0.72 * horizonBand)
        * (0.35 + 0.65 * transmission) * lumBoost * atmoVis * 0.72);

    // Gentle Rayleigh brightening on the sunlit side of the sky dome.
    float sunSide = smoothstep(-0.04, 0.25, elev) * pow(max(0.0, cosTheta * 0.5 + 0.5), 2.0);
    atmoAccum += mix(u_zenith, starCol.rgb, 0.45) * (sunSide * transmission * lumWeight * atmoVis * 0.16);

    // Mie forward-scattering corona plus subtle backlit diffraction ring during eclipse.
    float aboveHorizon = smoothstep(-0.08, 0.06, elev);
    float mieAtmo = mix(0.28, 1.0, atmoVis);
    float corona = (exp(-ang * 4.5) * 0.42 + exp(-ang * 14.0) * 0.65) * mieAtmo;
    float eclipseHalo = 0.12 * (1.0 - transmission) * exp(-ang * 11.0);
    mieAccum += starCol.rgb * (corona * transmission + eclipseHalo)
        * glareScl * glareGlobal * lumBoost * aboveHorizon;

    // Crisp solar disc (placed behind near-planet 3D foreground such as Chorda's Sky Ring).
    float disc = smoothstep(discR * 1.35, discR * 0.68, ang);
    vec3 coreColor = mix(starCol.rgb, vec3(1.0), 0.55) * 1.35;
    discAccum += coreColor * (disc * transmission * aboveHorizon * (0.65 + 0.35 * lumBoost));
}

void evalMoon(
    vec3 dir,
    float nightBoost,
    float cosmicReady,
    vec4 moonDir,
    vec4 moonCol,
    inout vec3 sky
){
    if(moonCol.a <= 0.5) return;
    float mLen = length(moonDir.xyz);
    if(mLen <= 0.0001) return;
    vec3 mDir = moonDir.xyz / mLen;
    float phase = clamp(moonDir.w, 0.0, 1.0);
    float cosM = clamp(dot(dir, mDir), -1.0, 1.0);
    float angM = acos(cosM);
    float above = smoothstep(-0.04, 0.08, mDir.z);

    float aureole = exp(-angM * 16.0) * 0.22 * phase * above * nightBoost;
    sky += moonCol.rgb * aureole;

    if(cosmicReady < 0.5){
        float md = smoothstep(0.036, 0.022, angM) * above;
        sky = mix(sky, moonCol.rgb * (0.35 + 0.65 * phase), md * 0.85);
    }
}

void main(){
    vec2 p = v_uv * 2.0 - 1.0;
    vec3 dir = normalize(vec3(p.x * halfTan, p.y * halfTan, 1.0));
    float up = clamp(dir.z, 0.0, 1.0);
    float horizonBand = pow(1.0 - up, 2.4);

    float atmoDensity = clamp(u_atmo.x, 0.0, 2.0);
    float atmoVis = clamp(atmoDensity, 0.0, 1.0);
    float glareGlobal = max(0.0, u_atmo.y);
    float starVis = clamp(u_atmo.z, 0.0, 2.0);
    float cosmicReady = u_atmo.w;

    float daylight = clamp(u_daylight.x, 0.0, 1.5);
    float eclipseLoss = clamp(u_daylight.y, 0.0, 1.0);
    float nightFactor = clamp(u_daylight.z, 0.0, 1.0);
    float orbitalMode = clamp(u_daylight.w, 0.0, 1.0);
    float atmoScale = 1.0 - 0.88 * orbitalMode;

    // Base Rayleigh zenith-to-horizon atmospheric gradient and night/space floor.
    vec3 daySky = mix(u_horizon, u_zenith, pow(up, 0.62));
    vec3 spaceFloor = vec3(0.006, 0.010, 0.022);
    vec3 nightFloor = mix(vec3(0.026, 0.044, 0.092), vec3(0.014, 0.024, 0.056), pow(up, 0.72));
    vec3 baseFloor = mix(spaceFloor, nightFloor, atmoVis * atmoScale);

    vec3 sky = baseFloor
        + daySky * (clamp(daylight, 0.0, 1.25) * clamp(atmoDensity, 0.0, 1.35)
            * (1.0 - 0.55 * eclipseLoss) * atmoScale);
    sky += u_twilight * (0.28 * eclipseLoss * horizonBand * atmoVis * (1.0 - nightFactor) * atmoScale);

    // Steady procedural or custom cubemap starfield (zero time flicker on paused ice).
    float starReveal = clamp(nightFactor * 1.15 + eclipseLoss * 0.65
        + (1.0 - atmoVis) * 0.95 + orbitalMode * 0.85, 0.0, 1.0);
    float dayVeil = clamp(daylight * atmoVis * (1.0 - eclipseLoss) * atmoScale * 0.92, 0.0, 0.92);
    float starGain = starVis * starReveal * (1.0 - dayVeil) * smoothstep(0.02, 0.25, up);

    vec2 cosmicUv = vec2(1.0 - v_uv.x, v_uv.y);
    if(u_hasStarfield > 0.5){
        vec3 customStars = texture2D(u_starfield, cosmicUv).rgb;
        sky += customStars * ((0.22 + 0.88 * starReveal) * (1.0 - dayVeil * 0.85) * max(starVis, 0.5));
    }else if(starGain > 0.005){
        vec2 sp = dir.xy / (dir.z + 0.35);
        vec3 stars = starLayer(sp, 28.0, 0.86, 0.24, 1.05)
            + starLayer(sp + vec2(13.7, -7.3), 62.0, 0.82, 0.28, 0.58);
        sky += stars * starGain;
    }

    // Balance multi-star glare and twilight proportionally by stellar luminosity.
    float totalLum = 0.001;
    if(u_starCount > 0 && u_starMeta0.w > 0.5) totalLum += max(0.0, u_starDir0.w);
    if(u_starCount > 1 && u_starMeta1.w > 0.5) totalLum += max(0.0, u_starDir1.w);
    if(u_starCount > 2 && u_starMeta2.w > 0.5) totalLum += max(0.0, u_starDir2.w);
    if(u_starCount > 3 && u_starMeta3.w > 0.5) totalLum += max(0.0, u_starDir3.w);

    vec3 atmoAccum = vec3(0.0);
    vec3 discAccum = vec3(0.0);
    vec3 mieAccum = vec3(0.0);
    float effAtmo = atmoVis * atmoScale;

    if(u_starCount > 0) evalStar(dir, horizonBand, effAtmo, glareGlobal, totalLum, u_starDir0, u_starCol0, u_starMeta0, atmoAccum, discAccum, mieAccum);
    if(u_starCount > 1) evalStar(dir, horizonBand, effAtmo, glareGlobal, totalLum, u_starDir1, u_starCol1, u_starMeta1, atmoAccum, discAccum, mieAccum);
    if(u_starCount > 2) evalStar(dir, horizonBand, effAtmo, glareGlobal, totalLum, u_starDir2, u_starCol2, u_starMeta2, atmoAccum, discAccum, mieAccum);
    if(u_starCount > 3) evalStar(dir, horizonBand, effAtmo, glareGlobal, totalLum, u_starDir3, u_starCol3, u_starMeta3, atmoAccum, discAccum, mieAccum);

    sky += atmoAccum + discAccum;

    float moonBoost = clamp(nightFactor * 1.10 + eclipseLoss * 0.50 + (1.0 - effAtmo) * 0.60, 0.12, 1.0);
    if(u_moonCount > 0) evalMoon(dir, moonBoost, cosmicReady, u_moonDir0, u_moonCol0, sky);
    if(u_moonCount > 1) evalMoon(dir, moonBoost, cosmicReady, u_moonDir1, u_moonCol1, sky);

    // Composite real 3D celestial bodies (Chorda Sky Ring, moons, sibling planets, 3D suns).
    // PlanetRenderer renders with drawSkybox=false over a cleared black FBO (Bloom uses RGB888),
    // so empty sky pixels have rgb == 0 while all 3D bodies and rings have non-zero RGB.
    vec4 cosmic = cosmicReady > 0.5 ? texture2D(u_cosmic, cosmicUv) : vec4(0.0);
    float peak = max(cosmic.r, max(cosmic.g, cosmic.b));
    float solid = cosmicReady > 0.5 ? smoothstep(0.012, 0.065, peak) : 0.0;
    if(cosmicReady > 0.5){
        float selfLum = smoothstep(0.55, 0.95, peak);
        float haze = clamp(effAtmo * daylight * (1.0 - 0.65 * eclipseLoss)
            * (0.12 + 0.20 * horizonBand), 0.0, 0.36);
        vec3 objColor = mix(cosmic.rgb, max(cosmic.rgb, daySky * 0.92), haze * (1.0 - selfLum));
        // Keep bright 3D solar discs and metallic ring edges vivid against the sky.
        sky = mix(sky, max(objColor, cosmic.rgb), solid);
        // Preserve soft 3D bloom spillover around suns and emissive beacons.
        vec3 cosmicGlow = cosmic.rgb * (1.0 - solid);
        sky += cosmicGlow * (0.55 + 0.45 * (1.0 - effAtmo * daylight * 0.50));
    }

    // Wrap solar Mie scattering softly around near-foreground edges without washing out silhouettes.
    sky += mieAccum * mix(1.0, 0.45, solid);

    // Gentle filmic highlight roll-off.
    vec3 rgb = sky / (1.0 + 0.20 * max(sky - vec3(0.85), vec3(0.0)));
    gl_FragColor = vec4(clamp(rgb, 0.0, 1.0), 1.0);
}
