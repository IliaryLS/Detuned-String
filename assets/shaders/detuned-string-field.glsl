uniform sampler2D u_height;
uniform sampler2D u_source;
uniform vec4 u_area;
uniform vec2 u_cell;
uniform vec2 u_wind;
uniform sampler2D u_swell;
uniform float u_radiating;
uniform sampler2D u_exposure;
uniform vec4 u_seaArea;
uniform vec2 u_surf;

// Break up only the lip of a crest. These two smooth scales move with
// the surface so the foam does not sparkle or repeat with the ship clock.
float lipTexture(vec2 p){
    float a = dot(p, vec2(0.25, -0.31)) + u_time * 0.052;
    float b = dot(p, vec2(0.57, 0.36)) - u_time * 0.084;
    return 0.76 + 0.16 * sin(a + 1.4 * sin(0.4 * b)) + 0.08 * sin(b + 1.8 * sin(a));
}

float waveHeight(vec2 uv){
    vec2 h = texture2D(u_height, uv).rg;
    return (h.x * 256.0 + h.y) * (255.0 / 32768.0) - 1.0;
}

// Returned values are world-space refraction, relative brightness, and
// curvature for breaking up a reflection at this same surface point.
vec4 rippleField(vec2 pos, vec3 incident, out float foam){
    foam = 0.0;
    if(u_area.z == 0.0) return vec4(0.0);
    vec2 uv = (pos - u_area.xy) * u_area.zw;
    if(any(lessThan(uv, u_cell)) || any(greaterThan(uv, 1.0 - u_cell))) return vec4(0.0);
    vec4 source = texture2D(u_source, uv);
    if(source.a < 0.003) return vec4(0.0);
    // A rotated stencil averages the slope across the orthogonal direction
    // using the same four bilinear reads, including between simulation cells.
    // Whole-cell offsets give each sample identical bilinear weights.
    // Sub-cell second differences made gridded highlights at the bow.
    vec2 d = u_cell;
    float ne = waveHeight(uv + d), sw = waveHeight(uv - d);
    float nw = waveHeight(uv + vec2(-d.x, d.y)), se = waveHeight(uv + vec2(d.x, -d.y));
    vec2 slope = vec2(ne + se - nw - sw, ne + nw - se - sw) * 0.5;
    float centre = waveHeight(uv);
    float crown = 4.0 * centre - ne - nw - se - sw;
    float curvature = abs(crown) * 0.5;
    // A sub-texel deadband prevents the last rounding bit from shimmering.
    slope = sign(slope) * max(abs(slope) - 0.00055, vec2(0.0));
    // Positive height and convexity select the raised front of a real
    // impact. Keep circular impact crests smooth instead of noisy lumps.
    float ridge = centre - 0.06 * crown;
    float breaking = smoothstep(0.0018, 0.020, 0.10 * crown + 0.44 * ridge)
        * smoothstep(0.0012, 0.015, ridge);
    float lip = 0.0;
    if(u_radiating > 0.5){
        vec4 radiated = texture2D(u_swell, uv);
        slope += (radiated.rb - radiated.ga) * 0.074;
        // Equal contributions to both halves of a signed pair preserve
        // tilt and carry the crest through the same additive wave pass.
        lip = min(min(radiated.r, radiated.g), min(radiated.b, radiated.a));
        lip = smoothstep(0.025, 0.22, lip);
    }
    float surf = max(breaking, lip);
    if(surf > 0.001){
        float froth = lipTexture(pos);
        // Keep expanding impact rings clean and refractive while bow lips keep frothy breakup.
        float impactFoam = breaking * mix(0.84, 1.0, smoothstep(0.45, 0.95, froth)) * 0.09;
        float wakeFoam = lip * smoothstep(0.32, 0.98, froth) * 0.35;
        foam = u_surf.y * max(impactFoam, wakeFoam);
    }
    vec2 offset = clamp(-(17.0 + 10.0 * u_surf.y * surf) * slope, -1.9, 1.9);
    vec2 bank = uv + offset * u_area.zw;
    if(texture2D(u_source, bank).a < source.a * 0.88) offset = vec2(0.0);
    // Project both suns onto the local normal. A flat elevated patch
    // has no highlight. Only steep, breaking fronts get a soft glint.
    float facing = dot(slope, incident.xy);
    float light = (5.2 + 2.6 * u_surf.y) * facing;
    light -= 0.11 * u_surf.y * smoothstep(0.004, 0.042, -centre) * incident.z;
    float crest = (0.14 * smoothstep(0.005, 0.038, length(slope))
        + 0.06 * smoothstep(0.004, 0.038, curvature)) * incident.z;
    float gain = min(1.0, incident.z);
    return vec4(offset, clamp(light + crest, -0.22 * gain, 0.48 * gain), curvature);
}

// Long ocean rollers. Two intersecting swells move through a slower
// envelope. Crest sharpening compresses the front and broadens the trough.
// Compute the same displacement for native water and its reflected images.
void sea(vec2 p, vec3 sun, inout vec4 field, inout float foam){
    if(u_seaArea.z <= 0.0) return;
    vec2 uv = (p - u_seaArea.xy) * u_seaArea.zw;
    vec3 water = texture2D(u_exposure, uv).rgb;
    vec2 flow = (water.gb * 255.0 - 128.0) / 64.0;
    float depth = water.r * u_surf.x;
    // Two overlapping advection cycles keep the ripples moving downstream
    // without winding up the texture at bends or jumping on a phase reset.
    if(dot(flow, flow) > 0.0004){
        vec2 cycle = fract(vec2(0.0, 0.5) + u_time / 144.0);
        vec2 a = p - flow * ((cycle.x - 0.5) * 19.0);
        vec2 b = p - flow * ((cycle.y - 0.5) * 19.0);
        float r = mix(sin(a.x * 0.39 + 1.6 * sin(a.y * 0.34)),
                      sin(b.x * 0.39 + 1.6 * sin(b.y * 0.34)), abs(2.0 * cycle.x - 1.0));
        field.xy += 0.85 * u_surf.x * flow * r;
        field.z += 0.115 * u_surf.x * length(flow) * r * sun.z;
        p -= flow * (3.2 + 1.2 * r);
    }
    if(depth < 0.001) return;
    vec2 dir = vec2(-0.53, -0.848);
    vec2 coord = vec2(dot(p, dir), dot(p, vec2(-dir.y, dir.x)));
    float time = u_time;
    float group = sin(dot(coord, vec2(0.022, 0.035)) - time * 0.012);
    float crossSea = dot(coord, vec2(0.058, -0.033)) - time * 0.056;
    float phase = coord.x * 0.043 - time * 0.045 + 0.78 * group + 0.34 * sin(crossSea);
    float peak = cos(phase), secondary = cos(crossSea);
    float envelope = 0.64 + 0.36 * sin(coord.y * 0.043 + time * 0.011 + secondary + group);
    float steep = sin(phase) * (1.0 + 0.76 * peak) * envelope;
    vec2 slope = dir * steep + vec2(-0.88, -0.47) * (0.31 * sin(crossSea) * (1.0 + 0.46 * secondary));
    float crest = smoothstep(0.72, 1.0, peak) * envelope;
    field.xy += (1.14 * slope + vec2(0.0, 0.50 * (peak + 0.32 * secondary))) * depth;
    field.z += depth * (0.128 * dot(slope, sun.xy) + (0.065 * crest - 0.038 * (1.0 - peak)) * sun.z);
    float white = smoothstep(0.64, 1.04, crest + 0.24 * secondary);
    if(white > 0.001) foam += 0.21 * u_surf.y * white * depth * lipTexture(p);
}

vec4 waveField(vec2 pos, vec3 incident, out float foam){
    vec4 field = rippleField(pos, incident, foam);
    sea(pos, incident, field, foam);
    foam = min(foam, 0.60);
    float speed = length(u_wind);
    if(speed > 0.001){
        vec2 dir = u_wind / speed;
        float along = dot(pos, dir), crosswind = dot(pos, vec2(-dir.y, dir.x));
        float a = along * 0.49 - u_time * 0.34;
        float b = crosswind * 0.14 + along * 0.13 - u_time * 0.07;
        float slope = speed * (sin(a + 0.74 * sin(b)) + 0.38 * sin(1.72 * a - b));
        field.xy -= 0.32 * slope * dir;
        field.z += 0.09 * slope * dot(dir, incident.xy);
    }
    return field;
}
