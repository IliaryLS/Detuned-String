varying vec4 v_col;
varying vec4 v_detail;

// Fine seams are painted on the metal. Silhouettes, bevels and openings live in the mesh.
float line(float d, float width){
    return 1.0 - smoothstep(width * 0.45, width, abs(d));
}

void main(){
    vec3 paint = v_col.rgb;
    float kind = v_detail.z;
    if(kind > 0.1 && v_detail.w > 0.0){
        vec2 uv = v_detail.xy;
        vec2 q = abs(uv - 0.5);
        if(kind < 0.375){
            // Recessed inspection hatch with clipped corners, a lip and two latch slots.
            float edge = max(max(q.x - 0.43, (q.y - 0.36) * 0.25), q.x + q.y * 0.25 - 0.48);
            paint *= 1.0 - 0.46 * line(edge, 0.019) + 0.14 * line(edge + 0.024, 0.015);
            float latch = line(q.x - 0.32, 0.048) * line(uv.y - 0.49, 0.078);
            paint *= 1.0 - 0.65 * latch;
        }else if(kind < 0.625){
            // Three inset sections per shade. The metallic edge stays bright on a tilted vane.
            float edge = max(q.x, q.y);
            float trim = line(edge - 0.45, 0.036);
            float joint = line(q.y - 0.15, 0.031);
            paint *= 0.82 + uv.x * 0.26 + trim * 0.48 - joint * 0.49;
            paint *= 1.0 - 0.36 * smoothstep(0.46, 0.49, edge);
        }else{
            // Recessed window belt on the four clipped corners of each interchange.
            float band = 1.0 - smoothstep(0.24, 0.29, q.x);
            paint *= 1.0 - band * 0.70;
            float slit = line(q.x, 0.084) * line(q.y - 0.21, 0.154);
            paint += vec3(0.97, 0.64, 0.27) * slit;
        }
    }
    gl_FragColor = vec4(mix(v_col.rgb, paint, v_detail.w), 1.0);
}
