package com.retrocam.filmengine


/**
 * The single GLSL ES 3.00 film shader used by BOTH the preview ([FilmCameraEffect]) and the
 * capture ([OffscreenFilmRenderer]) paths. The only difference between the paths is the scene
 * sampler type (samplerExternalOES vs sampler2D), switched by a tiny prefix.
 *
 * Conventions
 *  - `vUv` is the output-image UV with the origin at the top-left (y down), 0..1 over the whole
 *    output (also across tiles of a tiled capture).
 *  - Spatial quantities (grain size, CA, halation radius, edge blur) are given at
 *    [FilmParams.REFERENCE_SHORT_EDGE] and scaled by `min(w, h) / 1080` in the shader.
 *  - "r" is the normalised radial distance from the centre: 0 at centre, 1 at the corners.
 */
internal object FilmShader {

    const val VERTEX: String = """#version 300 es
layout(location = 0) in vec2 aPos;   // 0..1 quad corners
uniform vec4 uQuadRect;              // x0, y0, w, h of this draw within the full output (GL-up 0..1)
uniform float uTopDown;              // 1: output row 0 is the image top (capture), 0: GL-up (preview)
out vec2 vUv;
void main() {
    gl_Position = vec4(aPos * 2.0 - 1.0, 0.0, 1.0);
    vec2 st = uQuadRect.xy + aPos * uQuadRect.zw;
    vUv = vec2(st.x, mix(1.0 - st.y, st.y, uTopDown));
}
"""

    private fun prefix(external: Boolean): String = buildString {
        append("#version 300 es\n")
        if (external) {
            append("#extension GL_OES_EGL_image_external_essl3 : require\n")
            append("#define SCENE_SAMPLER samplerExternalOES\n")
            append("#define GLOW_TAPS ${FilmMath.GLOW_TAPS_PREVIEW}\n")
        } else {
            append("#define SCENE_SAMPLER sampler2D\n")
            append("#define SCENE_MIPS 1\n") // the capture texture has mipmaps; external textures cannot
            append("#define GLOW_TAPS ${FilmMath.GLOW_TAPS_CAPTURE}\n")
        }
        append("precision highp float;\nprecision highp int;\nprecision highp sampler2D;\nprecision highp sampler3D;\n")
        if (external) append("precision highp samplerExternalOES;\n")
    }

    fun fragmentSource(external: Boolean): String = prefix(external) + BODY

    /** Plain box-filtered copy of the scene, used for the tiny highlight read-back (preview only). */
    fun passthroughSource(external: Boolean): String = prefix(external) + """
in vec2 vUv;
out vec4 fragColor;
uniform SCENE_SAMPLER uScene;
uniform mat4 uTexMat;
uniform float uTopDown;
uniform vec2 uCell;   // size of one output texel in UV
vec3 fetch(vec2 uv) {
    float t = mix(1.0 - uv.y, uv.y, uTopDown);
    return texture(uScene, (uTexMat * vec4(uv.x, t, 0.0, 1.0)).xy).rgb;
}
void main() {
    vec3 acc = vec3(0.0);
    for (int j = 0; j < 4; j++) {
        for (int i = 0; i < 4; i++) {
            acc += fetch(vUv + (vec2(float(i), float(j)) - 1.5) * 0.25 * uCell);
        }
    }
    fragColor = vec4(acc / 16.0, 1.0);
}
"""

    private val BODY: String = """
in vec2 vUv;
out vec4 fragColor;

uniform SCENE_SAMPLER uScene;
uniform sampler3D uLut;
uniform mat4 uTexMat;
uniform float uTopDown;
uniform vec2 uRes;            // full output size in px
uniform float uScale;         // min(w,h) / 1080
uniform int uSeed;       // grain, tape and sensor noise: changes every preview frame
uniform int uShotSeed;   // leaks and dust: fixed for the whole preview / shot

uniform float uExposureMul;   // 2^EV
uniform float uBlackLift;
uniform float uContrast;
uniform float uSaturation;
uniform vec3 uColorShift;
uniform float uLutSize;

uniform float uCaPx;
uniform float uEdgeSoft;
uniform vec3 uFlash;          // hotspot size, falloff, strength
uniform vec3 uFlashTint;
uniform float uFlashBg;       // flash background drop (0 = off)
uniform sampler2D uIllum;     // film flash: small blurred ambient-illumination map (gamma encoded RGB, row 0 = top) + proximity in alpha; capture only
uniform vec4 uRelight;        // film flash: effective strength (0 = stage skipped), ambient drop, depth amount, cast shadow
uniform vec4 uRelightSubj;    // film flash: subject centre (uv, y down), light radius in frame heights, 0
uniform vec3 uRelightTint;    // film flash: flash light colour
uniform float uHalStrength;
uniform vec3 uHalTint;
uniform vec4 uFlare;          // style (0 none, 1 warm, 2 rainbow), strength, centre x, centre y
uniform vec4 uLeak;           // strength, angle, offset, shape
uniform vec3 uLeakTint;
uniform float uBloom;         // lens glow
uniform vec4 uVideo;          // analogue tape: chroma bleed px, luma softness px, scanlines, tape noise (all 0 = off)
uniform vec4 uDigital;        // early digital: sensor pixel px, sharpening, chroma noise, JPEG blocking (x 0 = off)
uniform float uDust;          // specks, hairs, scratches
uniform vec2 uVig;            // strength, softness
uniform float uMono;          // 1 = black-and-white film
uniform vec3 uGrain;          // amount, size px at reference, colour independence
uniform float uStrength;      // 0..1 filter strength (1 = full film look, 0 = untouched input)

const vec3 LUMA = vec3(${FilmMath.LUMA_R}, ${FilmMath.LUMA_G}, ${FilmMath.LUMA_B});
const float GAMMA = ${FilmMath.GAMMA};

#ifdef SCENE_MIPS
vec3 fetchLod(vec2 uv, float lod) {
    float t = mix(1.0 - uv.y, uv.y, uTopDown);
    return textureLod(uScene, (uTexMat * vec4(uv.x, t, 0.0, 1.0)).xy, lod).rgb;
}
vec3 fetch(vec2 uv) { return fetchLod(uv, 0.0); }
#else
vec3 fetch(vec2 uv) {
    float t = mix(1.0 - uv.y, uv.y, uTopDown);
    return texture(uScene, (uTexMat * vec4(uv.x, t, 0.0, 1.0)).xy).rgb;
}
vec3 fetchLod(vec2 uv, float lod) { return fetch(uv); }
#endif
// Mip level whose texels are about `px` output pixels wide.
float lodFor(float px) { return max(0.0, log2(max(px, 1.0))); }

uint pcg(uint v) {
    uint s = v * 747796405u + 2891336453u;
    uint w = ((s >> ((s >> 28u) + 4u)) ^ s) * 277803737u;
    return (w >> 22u) ^ w;
}
float hash2(vec2 cell, uint seed) {
    uvec2 q = uvec2(ivec2(cell));
    uint h = pcg(q.x ^ pcg(q.y ^ pcg(seed)));
    return float(h >> 8) * (1.0 / 16777216.0);
}
// Smooth value noise, three independent channels from one hash per lattice point, each about -1..1.
vec3 noise3(vec2 gp, uint seed) {
    vec2 cell = floor(gp);
    vec2 fr = gp - cell;
    fr = fr * fr * (3.0 - 2.0 * fr);
    vec3 n[4];
    for (int i = 0; i < 4; i++) {
        uvec2 q = uvec2(ivec2(cell) + ivec2(i & 1, i >> 1));
        uint h = pcg(q.x ^ pcg(q.y ^ pcg(seed)));
        n[i] = vec3(uvec3(h, h >> 10, h >> 20) & 1023u) / 511.5 - 1.0;
    }
    return mix(mix(n[0], n[1], fr.x), mix(n[2], n[3], fr.x), fr.y);
}
vec3 hueColor(float h) {
    return clamp(abs(fract(h + vec3(0.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
}

// ---- film flash relight (CPU reference: RelightMath.apply). s = sRGB-ish scene colour, uv/asp/r = position terms ----
vec3 relight(vec3 s, vec2 uv, vec2 asp, float r) {
    vec3 lin = pow(max(s, 0.0), vec3(GAMMA));
    vec4 map = texture(uIllum, uv);
    vec3 ill = pow(map.rgb, vec3(GAMMA));
    float near = map.a;
    float il = dot(ill, LUMA);
    vec3 illc = max(vec3(il) + (ill - il) * ${RelightMath.CHROMA_KEEP}, vec3(${RelightMath.ILLUM_FLOOR}));
    vec3 alb = min(lin / illc, vec3(${RelightMath.ALBEDO_MAX}));
    vec2 dv = (uv - uRelightSubj.xy) * asp;
    float d = length(dv) / uRelightSubj.z;
    float q = 1.0 / (1.0 + d * d);
    float light = (q * q) * (1.0 - ${RelightMath.COVER_DROP} * smoothstep(0.55, 1.1, r));
    // Inverse square: the background is further away than the subject.
    float dist = 1.0 + ${RelightMath.DEPTH_RATIO} * (1.0 - near);
    light *= mix(1.0, 1.0 / (dist * dist), uRelight.z);
    vec3 o = lin * (1.0 - uRelight.y * (1.0 - light));
    // Cast shadow: something nearer stands between this point and the flash.
    float occ = texture(uIllum, uv - vec2(${RelightMath.SHADOW_X} / asp.x, ${RelightMath.SHADOW_Y})).a - near;
    light *= 1.0 - uRelight.w * smoothstep(0.06, 0.3, occ);
    o += alb * uRelightTint * (uRelight.x * light);
    // Sheen: near parts clearly brighter than their surroundings reflect the flash itself.
    float rel = dot(lin, LUMA) / max(il, ${RelightMath.ILLUM_FLOOR});
    o += uRelightTint * (${RelightMath.SHEEN} * smoothstep(1.15, 1.9, rel) * near * uRelight.x * light);
    float m = max(o.r, max(o.g, o.b));
    if (m > ${RelightMath.SHOULDER_KNEE}) {
        float span = 1.0 - ${RelightMath.SHOULDER_KNEE};
        float m2 = ${RelightMath.SHOULDER_KNEE} + span * (1.0 - exp(-(m - ${RelightMath.SHOULDER_KNEE}) / span));
        o *= m2 / m;
        o = mix(o, vec3(dot(o, LUMA)), ${RelightMath.ROLL_DESAT} * smoothstep(${RelightMath.SHOULDER_KNEE}, 1.5, m));
    }
    return pow(clamp(o, 0.0, 1.0), vec3(1.0 / GAMMA));
}

// ---- flare: glare around the light, aperture star, lens ghosts mirrored through the centre (all in frame heights) ----
// Coated-glass ghost: a soft disc with a brighter rim whose colour channels focus at slightly different sizes.
vec3 ghost(vec2 p, vec2 at, float size, vec3 tint) {
    float a = atan(p.y - at.y, p.x - at.x);
    float d = length(p - at) * (1.0 + 0.035 * cos(a * 6.0)); // six aperture blades
    vec3 e = vec3(d / size, d / (size * 0.965), d / (size * 0.93));
    vec3 body = smoothstep(vec3(1.0), vec3(0.82), e);
    vec3 rim = body * smoothstep(vec3(0.55), vec3(1.0), e);
    return tint * (body * 0.35 + rim * 0.65);
}
vec3 flareLayer(vec2 p) {
    vec2 asp = vec2(uRes.x / uRes.y, 1.0);
    vec2 f = (uFlare.zw - 0.5) * asp;
    vec2 d0 = p - f;
    float d = length(d0);
    float a = atan(d0.y, d0.x);
    bool warm = uFlare.x < 1.5;
    vec3 tone = warm ? vec3(1.0, 0.62, 0.30) : vec3(0.92, 0.95, 1.0);
    float veil = exp(-d / 0.32) * 0.30 + exp(-d * d / 0.010) * 0.55 + exp(-d * d / 0.0012) * 0.8;
    // Star: six main rays, with uneven length like a worn aperture.
    float ray = pow(abs(cos(a * 3.0 + 0.35)), 90.0) + 0.45 * pow(abs(cos(a * 5.0 + 1.1)), 140.0);
    float star = ray * exp(-d / (warm ? 0.11 : 0.15)) * 0.7;
    vec3 outc = tone * veil + mix(tone, vec3(1.0), 0.5) * star;
    if (warm) {
        outc += ghost(p, -f * 0.45, 0.045, vec3(1.0, 0.55, 0.18)) * 0.30;
        outc += ghost(p, -f * 0.80, 0.085, vec3(0.95, 0.42, 0.20)) * 0.20;
        outc += ghost(p, -f * 1.25, 0.030, vec3(0.45, 0.85, 0.40)) * 0.28;
        outc += ghost(p, f * 0.40, 0.022, vec3(1.0, 0.75, 0.40)) * 0.30;
    } else {
        // Uncoated plastic: a rainbow arc around the light plus coloured ghosts.
        float rr = (d - 0.30) / 0.045;
        float side = smoothstep(-0.2, 0.9, dot(d0, -f) / max(d * length(f), 1e-4));
        outc += hueColor(clamp(0.5 - rr * 0.28, 0.0, 0.8)) * exp(-rr * rr) * side * 0.34;
        outc += ghost(p, -f * 0.55, 0.060, vec3(0.35, 0.80, 0.95)) * 0.26;
        outc += ghost(p, -f * 0.95, 0.036, vec3(0.75, 0.40, 0.95)) * 0.30;
        outc += ghost(p, -f * 1.40, 0.100, vec3(0.30, 0.90, 0.50)) * 0.16;
        float perp = d0.y / 0.006;
        outc += vec3(0.45, 0.65, 1.0) * exp(-perp * perp) * exp(-abs(d0.x) / 0.30) * 0.35;
    }
    return clamp(outc * uFlare.y, 0.0, 1.0);
}

// Colour the film gives to extra light, at the strength of that light (so dark tones of the table add no haze).
vec3 onFilm(vec3 light) {
    float peak = max(light.r, max(light.g, light.b));
    if (peak < 1e-4) return vec3(0.0);
    return texture(uLut, (light / peak * (uLutSize - 1.0) + 0.5) / uLutSize).rgb * peak;
}

// ---- light leak: stray light exposing the roll through its edge ----
float leakBlob(float t, float along, float depth, float width) {
    return exp(-(t * t) / (depth * depth) - (along * along) / (width * width));
}
vec3 leakLayer(vec2 p, vec2 asp) {
    vec2 dir = vec2(cos(uLeak.y), sin(uLeak.y));
    vec2 perp = vec2(-dir.y, dir.x);
    float edge = dot(asp * 0.5, abs(dir));
    float t = edge - dot(p, dir);        // 0 at the edge the light enters from, growing inward
    float along = dot(p, perp) - (uLeak.z - 0.5) * 0.7;
    uint seed = uint(uShotSeed) + 977u;
    // Uneven, streaky density: the light creeps between film layers.
    float n = noise3(p * 2.6 + 40.0, seed).x * 0.6 + noise3(p * 6.5 + 80.0, seed).y * 0.25;
    float streak = noise3(vec2(dot(p, perp) * 9.0, 7.0), seed).z;
    float m;
    if (uLeak.w < 0.5) {
        m = leakBlob(t, along, 0.34 * (1.0 + 0.35 * n), 0.34);
    } else if (uLeak.w < 1.5) {
        float depth = 0.17 * (1.0 + 0.7 * n + 0.25 * streak);
        m = exp(-(t * t) / (depth * depth)) * (0.8 + 0.2 * streak);
    } else {
        float t2 = edge + dot(p, dir);
        m = leakBlob(t, along, 0.24 * (1.0 + 0.4 * n), 0.42) + 0.65 * leakBlob(t2, along + 0.25, 0.16, 0.30);
    }
    m *= 1.0 + 0.35 * n;
    // Exposure, not paint: weak light is deep red-orange, strong light burns through yellow to white.
    vec3 dose = (uLeakTint * 2.6 + vec3(0.9, 0.28, 0.06)) * (max(m, 0.0) * uLeak.x * 1.7);
    dose += vec3(1.6, 1.1, 0.7) * pow(max(m, 0.0), 4.0) * uLeak.x;
    return 1.0 - exp(-dose);
}

// ---- analogue tape: detail and colour have very different bandwidth along the line ----
vec3 tape(vec2 uv) {
    float px = uScale / uRes.x;          // one reference pixel, horizontally, in UV
    float line = floor(uv.y * 480.0);
    uint seed = uint(uSeed) + 53u;
    float hs = smoothstep(0.978, 0.984, uv.y); // head switching: the last lines are torn sideways
    float jit = (hash2(vec2(line, 3.0), seed) - 0.5) * 1.6 + sin(uv.y * 21.0 + float(uSeed & 63)) * 0.9;
    uv.x += (jit * px + hs * (0.02 + 0.05 * hash2(vec2(floor(line / 2.0), 9.0), seed))) * uVideo.w;
    float ls = uVideo.y * px;
    float lodY = lodFor(uVideo.y * uScale * 0.5);
    float y0 = dot(fetchLod(uv, lodY), LUMA);
    float y1 = dot(fetchLod(uv - vec2(ls, 0.0), lodY) + fetchLod(uv + vec2(ls, 0.0), lodY), LUMA) * 0.5;
    float y2 = dot(fetchLod(uv - vec2(ls * 2.6, 0.0), lodY) + fetchLod(uv + vec2(ls * 2.6, 0.0), lodY), LUMA) * 0.5;
    float y = mix(y0, y1, 0.45);
    y += 0.75 * (y - y2);                // the recorder's crude edge enhancement rings on hard edges
    vec3 ca = vec3(0.0);
    float cw = 0.0;
    float st = uVideo.x * px / 4.0;
    float lodC = lodFor(uVideo.x * uScale * 0.25);
    for (int i = 0; i < 9; i++) {
        float k = float(i) - 5.5;        // colour lags to the right of the detail
        float w = 1.0 - abs(k + 1.5) / 5.5;
        ca += fetchLod(uv + vec2(k * st, 0.0), lodC) * w;
        cw += w;
    }
    ca /= cw;
    vec3 c = vec3(y) + (ca - dot(ca, LUMA));
    // Dropouts: short white comets where oxide is missing. Snow on the torn lines.
    float drop = hash2(vec2(line, 17.0), seed);
    if (drop < 0.006 * uVideo.w) {
        float x = (uv.x - hash2(vec2(line, 19.0), seed)) / 0.16;
        c += vec3(0.55) * step(0.0, x) * exp(-x * 3.0) * step(x, 1.0);
    }
    c += hs * uVideo.w * (hash2(floor(uv * uRes / (2.0 * uScale)), seed) - 0.35) * 0.55;
    return clamp(c, 0.0, 1.0);
}

// ---- early digital: few pixels, hard sharpening, coarse JPEG colour ----
vec3 digital(vec2 uv) {
    float cell = max(uDigital.x * uScale, 1.0);
    vec2 g = uv * uRes / cell;
    vec2 f = fract(g) - 0.5;
    vec2 q = (floor(g) + 0.5 + f * abs(f) * 2.0) * cell / uRes;
    float lod = lodFor(cell);
    vec3 c = fetchLod(q, lod);
    vec2 e = vec2(max(cell, 1.3 * uScale)) / uRes;
    vec3 avg = (fetchLod(q + vec2(e.x, 0.0), lod) + fetchLod(q - vec2(e.x, 0.0), lod)
              + fetchLod(q + vec2(0.0, e.y), lod) + fetchLod(q - vec2(0.0, e.y), lod)) * 0.25;
    c += clamp(vec3(dot(c - avg, LUMA)) * 1.8 * uDigital.y, -0.2, 0.2);
    if (uDigital.w > 0.0) {
        float bc = 8.0 * max(cell, uScale);
        vec3 b = fetchLod((floor(uv * uRes / bc) + 0.5) * bc / uRes, lodFor(bc * 0.7));
        vec3 cc = c - dot(c, LUMA);
        c = dot(c, LUMA) + mix(cc, b - dot(b, LUMA), 0.55 * uDigital.w);
    }
    return clamp(c, 0.0, 1.0);
}

// ---- dust on the negative (light), dirt in the gate (dark), hairs and running scratches ----
float dust(vec2 pix) {
    uint seed = uint(uShotSeed) + 211u;
    float acc = 0.0;
    vec2 q = pix / (64.0 * uScale);
    vec2 cell = floor(q);
    float h = hash2(cell, seed);
    if (h < uDust * 0.16) {
        vec2 c = vec2(hash2(cell, seed + 1u), hash2(cell, seed + 2u)) * 0.7 + 0.15;
        vec2 d = (q - cell - c) * 64.0;
        float an = hash2(cell, seed + 3u) * 6.2831853;
        d = vec2(cos(an) * d.x + sin(an) * d.y, cos(an) * d.y - sin(an) * d.x);
        float sz = 0.7 + 1.6 * hash2(cell, seed + 4u);
        float s = 1.0 - smoothstep(sz * 0.6, sz * 1.25, length(d * vec2(1.0, 0.45 + hash2(cell, seed + 5u))));
        acc += s * (hash2(cell, seed + 6u) < 0.75 ? 0.75 : -0.6);
    }
    // Hairs: thin bent fibres, a handful per frame.
    q = pix / (330.0 * uScale);
    cell = floor(q);
    if (hash2(cell, seed + 8u) < uDust * 0.22) {
        vec2 d = (q - cell - 0.5) * 330.0;
        float an = hash2(cell, seed + 9u) * 6.2831853;
        d = vec2(cos(an) * d.x + sin(an) * d.y, cos(an) * d.y - sin(an) * d.x);
        float len = 30.0 + 50.0 * hash2(cell, seed + 10u);
        float bend = d.x * d.x * 0.012 * (hash2(cell, seed + 11u) - 0.3) + 4.0 * sin(d.x * 0.09);
        acc += (1.0 - smoothstep(0.35, 1.1, abs(d.y - bend))) * (1.0 - smoothstep(len * 0.8, len, abs(d.x))) * 0.5;
    }
    // Scratches run along the film transport.
    for (int i = 0; i < 2; i++) {
        float fi = float(i);
        float x = hash2(vec2(fi, 5.0), seed + 12u) * uRes.x + 2.0 * uScale * sin(pix.y / (190.0 * uScale) + fi * 2.0);
        float w = 1.0 - smoothstep(0.3, 1.0, abs(pix.x - x) / uScale);
        acc += w * max(0.0, noise3(vec2(fi * 9.0, pix.y / (120.0 * uScale)), seed + 13u).x) * uDust * 0.5;
    }
    return acc;
}

void main() {
    vec2 uv = vUv;
    float aspect = uRes.x / uRes.y;
    vec2 asp = vec2(aspect, 1.0);
    vec2 pix = uv * uRes;
    vec2 pxToUv = 1.0 / uRes;
    vec2 p = (uv - 0.5) * asp;
    float r = length(p) / (0.5 * length(asp));

    // 1. Sampling: tape, early digital, or a lens with chromatic aberration + edge softness
    vec3 col;
    if (uVideo.x > 0.0) {
        col = tape(uv);
    } else if (uDigital.x > 0.0) {
        col = digital(uv);
    } else if (uCaPx > 0.0) {
        vec2 dpx = (uv - 0.5) * uRes;
        vec2 dir = dpx / max(length(dpx), 1e-4);
        vec2 off = dir * (uCaPx * uScale * r * r) * pxToUv;
        col = vec3(fetch(uv + off).r, fetch(uv).g, fetch(uv - off).b);
    } else {
        col = fetch(uv);
    }
    float bw = uEdgeSoft * smoothstep(0.45, 1.1, r);
    if (bw > 0.002) {
        // Field curvature of a simple lens: smears outward more than sideways.
        vec2 radial = p / max(length(p), 1e-4);
        vec2 tang = vec2(-radial.y, radial.x);
        float reach = 7.0 * uScale * bw;
        vec3 sum = col;
        for (int i = 0; i < 8; i++) {
            float a = float(i) * 0.7853982 + 0.39;
            float k = ((i & 1) == 0) ? 1.0 : 0.55;
            vec2 o = (radial * cos(a) * 1.35 + tang * sin(a) * 0.75) * reach * k;
            sum += fetchLod(uv + o * pxToUv, lodFor(reach * 0.5));
        }
        col = mix(col, sum / 9.0, min(1.0, bw * 2.0));
    }

    // 1a. Film flash (capture only, uRelight.x = 0 in the preview): light the scene before the film sees it.
    // It replaces the plain background drop of 1b (the ambient drop is part of the relight).
    bool relit = uRelight.x > 0.0;
    if (relit) {
        col = relight(col, uv, asp, r);
    }

    // 1b. Flash background falloff: the flash lights the near subject, the dark far background drops
    // toward black (before exposure/LUT so the film's own black lift and tint still apply).
    if (uFlashBg > 0.0 && !relit) {
        float bl = dot(col, LUMA);
        float drop = uFlashBg * (1.0 - smoothstep(${FilmMath.BG_LUMA_LO}, ${FilmMath.BG_LUMA_HI}, bl)) * mix(${FilmMath.BG_RADIAL_MIN}, 1.0, clamp(r, 0.0, 1.0));
        col *= 1.0 - clamp(drop, 0.0, 1.0);
    }

    // 2. Exposure (gamma-ish linear space)
    vec3 c = col;
    if (uExposureMul != 1.0) {
        c = pow(max(c, 0.0), vec3(GAMMA)) * uExposureMul;
        c = clamp(pow(c, vec3(1.0 / GAMMA)), 0.0, 1.0);
    }
    // 3. Contrast around mid grey, black lift
    c = (c - 0.5) * uContrast + 0.5;
    c = uBlackLift + c * (1.0 - uBlackLift);
    c = clamp(c, 0.0, 1.0);

    // 4. 3D LUT (half-texel corrected so an identity LUT is exact)
    c = texture(uLut, (c * (uLutSize - 1.0) + 0.5) / uLutSize).rgb;

    // 5. Saturation, 6. colour shift
    float l = dot(c, LUMA);
    c = clamp(mix(vec3(l), c, uSaturation), 0.0, 1.0);
    c = clamp(c + uColorShift, 0.0, 1.0);

    // 7. Flash look: the phone's real flash already lit the frame, so there is NO synthetic hotspot.
    // Only a subtle, uniform colour-temperature tint (uFlash.z = strength) remains.
    if (uFlash.z > 0.0) {
        c = clamp(c * mix(vec3(1.0), uFlashTint, ${FilmMath.FLASH_TINT_MIX} * uFlash.z), 0.0, 1.0);
    }

    // 8. Glow. Halation: light that went through the film bounces off its base and re-exposes the red layer from behind,
    // a tight red-orange rim. Bloom: the lens itself spreads light, wide and in the colour of the source.
    if (uHalStrength > 0.0 || uBloom > 0.0) {
        float rHal = ${FilmMath.HAL_RADIUS_PX} * uScale * (0.8 + 0.5 * uHalStrength);
        float rBloom = ${FilmMath.BLOOM_RADIUS_PX} * uScale;
        float reach = uBloom > 0.0 ? rBloom * 1.5 : rHal * 1.8;
        float ign = fract(52.9829189 * fract(dot(pix, vec2(0.06711056, 0.00583715))));
        float hal = 0.0;
        float hw = 0.0;
        vec3 blo = vec3(0.0);
        float blw = 0.0;
        for (int i = 0; i < GLOW_TAPS; i++) {
            float k = (float(i) + ign) / float(GLOW_TAPS);
            float rr = reach * k * sqrt(k);               // more samples near the centre
            float area = k * k;                           // ring area each sample stands for
            float a = float(i) * 2.3999632 + ign * 6.2831853;
            vec3 s = fetchLod(uv + vec2(cos(a), sin(a)) * rr * pxToUv, lodFor(rr * 0.45)) * uExposureMul;
            float ls = dot(s, LUMA);
            float wh = area * exp(-(rr * rr) / (rHal * rHal));
            hal += wh * smoothstep(${FilmMath.HAL_LUMA_LO}, 1.0, ls);
            hw += wh;
            float wb = area * exp(-(rr * rr) / (rBloom * rBloom));
            blo += wb * s * smoothstep(${FilmMath.BLOOM_LUMA_LO}, 1.0, ls);
            blw += wb;
        }
        // Where the picture is already burnt out the scatter adds nothing visible.
        float own = smoothstep(0.7, 1.0, dot(c, LUMA));
        vec3 glow = uHalTint * (hal / max(hw, 1e-5) * uHalStrength * ${FilmMath.HAL_GAIN} * (1.0 - 0.75 * own));
        // The film sees this light too: grade its colour, so it is grey on black-and-white film and red on redscale.
        glow += onFilm(blo / max(blw, 1e-5)) * (uBloom * ${FilmMath.BLOOM_GAIN});
        c = 1.0 - (1.0 - c) * (1.0 - clamp(glow, 0.0, 1.0));
    }

    // 9. Flare
    if (uFlare.x > 0.5 && uFlare.y > 0.0) {
        vec3 fl = flareLayer(p);
        if (uMono > 0.5) fl = onFilm(fl);
        c = 1.0 - (1.0 - c) * (1.0 - fl);
    }

    // 10. Light leak
    if (uLeak.x > 0.0) {
        vec3 lk = leakLayer(p, asp);
        if (uMono > 0.5) lk = onFilm(lk);
        c = 1.0 - (1.0 - c) * (1.0 - lk);
    }

    // 11. Vignette
    if (uVig.x > 0.0) {
        float v = smoothstep(mix(0.85, 0.0, uVig.y), 1.05, r);
        c *= 1.0 - uVig.x * v;
    }

    // 11b. Tape line structure
    if (uVideo.z > 0.0) {
        float period = 3.0 * uScale;
        // Fades out on pictures too small to show single lines (otherwise they beat into moire bands).
        c *= 1.0 - uVideo.z * smoothstep(1.6, 2.6, period) * (0.5 + 0.5 * cos(pix.y * 6.2831853 / period));
    }

    // 11c. Dust and scratches
    if (uDust > 0.0) {
        c = clamp(c + dust(pix), 0.0, 1.0);
    }

    // 12. Grain: overlapping crystals of two sizes with a slight independence of the colour layers. Strongest where some
    // crystals developed and others did not (mid-tones), weak in clear film and solid black; scaled to the output size.
    float lc = dot(c, LUMA);
    if (uGrain.x > 0.0) {
        float rawSize = uGrain.y * uScale * ${FilmMath.GRAIN_SIZE_MUL};
        float size = max(rawSize, 1.0);
        float avg = clamp(rawSize / size, 0.35, 1.0); // several crystals share a pixel of a small picture and average out
        uint seed = uint(uSeed);
        // The second layer is turned and finer so no lattice shows.
        vec3 n1 = noise3(pix / size, seed);
        vec2 rp = vec2(0.8 * pix.x - 0.6 * pix.y, 0.6 * pix.x + 0.8 * pix.y);
        vec3 n2 = noise3(rp / max(size * 0.62, 1.0) + 311.0, seed + 71u);
        float n = (n1.x * 0.62 + n2.x * 0.55) * ${FilmMath.GRAIN_NOISE_GAIN};
        vec3 chroma = vec3(n1.y, n2.y, n1.z);
        chroma -= dot(chroma, vec3(1.0 / 3.0));
        float w = smoothstep(0.0, 0.32, lc) * (1.0 - 0.8 * smoothstep(0.55, 1.0, lc));
        c += (vec3(n) + chroma * (${FilmMath.GRAIN_CHROMA} * uGrain.z)) * (${FilmMath.GRAIN_AMP} * uGrain.x * w * avg);
    }
    // 12b. Sensor noise of a small chip: blotchy colour, worst in the shadows
    if (uDigital.z > 0.0) {
        float cs = max(uDigital.x, 1.0) * uScale;
        vec3 n = noise3(pix / (cs * 4.5), uint(uSeed) + 401u) * 0.6 + noise3(pix / (cs * 1.6) + 97.0, uint(uSeed) + 409u) * 0.5;
        n -= dot(n, LUMA) * 0.55;
        c += n * (0.075 * uDigital.z * (1.0 - 0.8 * smoothstep(0.15, 0.75, lc)));
    }

    c = clamp(c, 0.0, 1.0);
    // 13. Filter strength: blend with the plain input sample (no CA, edge blur, grain or vignette).
    // The branch keeps strength 1 bit-identical to the unblended result.
    if (uStrength < 1.0) {
        c = mix(fetch(uv), c, uStrength);
    }
    fragColor = vec4(c, 1.0);
}
"""
}
