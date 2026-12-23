/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.fx

/**
 * AGSL sources of the overlay effects (fingerprint, face, hardware buttons). Every shader is
 * [PRELUDE] + a `main`, returns premultiplied colour and is fed by [FxRun.applyUniforms]:
 * - `uP` main spring progress (0 -> 1, may overshoot), `uFade` alpha spring, `uAux` variant
 *   spring (second ring, pop, monotonic scan phase), `uScan` face scanning level 0..1;
 * - `uOrigin` sensor / camera / button centre, `uSize` reference radius in px, `uDir` inward unit
 *   normal for edge effects, `uC1` accent, `uC2` variant colour.
 *
 * Light is emitted with [glow] (rgb <= alpha, drawn SRC_OVER), so effects add light on top of the
 * screen the way One UI's do; iOS-like white specular details are mixed in sparingly.
 */
object LoxyFxShaders {
    const val PRELUDE =
        """
        uniform float2 uRes;
        uniform float2 uOrigin;
        uniform float uP;
        uniform float uFade;
        uniform float uAux;
        uniform float uScan;
        uniform float uSize;
        uniform float uDp;
        uniform float2 uDir;
        uniform float4 uC1;
        uniform float4 uC2;

        const float PI = 3.14159265;
        const float TAU = 6.2831853;

        float hash1(float2 q) { return fract(sin(dot(q, float2(127.1, 311.7))) * 43758.5453); }
        float vnoise(float2 q) {
          float2 i = floor(q);
          float2 f = fract(q);
          float2 u = f * f * (3.0 - 2.0 * f);
          float a = hash1(i);
          float b = hash1(i + float2(1.0, 0.0));
          float c = hash1(i + float2(0.0, 1.0));
          float d = hash1(i + float2(1.0, 1.0));
          return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
        }
        float band(float d, float r, float w) {
          float x = (d - r) / max(w, 0.001);
          return exp(-x * x);
        }
        float sdSeg(float2 p, float2 a, float2 b) {
          float2 pa = p - a;
          float2 ba = b - a;
          float h = clamp(dot(pa, ba) / max(dot(ba, ba), 0.0001), 0.0, 1.0);
          return length(pa - ba * h);
        }
        float sdBox(float2 q, float2 hs, float r) {
          r = min(r, min(hs.x, hs.y));
          float2 k = abs(q) - hs + r;
          return length(max(k, 0.0)) + min(max(k.x, k.y), 0.0) - r;
        }
        // Clockwise angle from 12 o'clock, 0..1 (screen y grows downwards).
        float clock01(float2 d) {
          float a = atan(d.x, -d.y);
          return a < 0.0 ? a / TAU + 1.0 : a / TAU;
        }
        float checkMark(float2 q, float s, float w) {
          float2 k = q / s;
          float d = min(sdSeg(k, float2(-0.55, 0.02), float2(-0.16, 0.42)),
                        sdSeg(k, float2(-0.16, 0.42), float2(0.58, -0.38))) * s;
          return smoothstep(w, w * 0.45, d);
        }
        half4 glow(float3 e) {
          e = clamp(e, 0.0, 1.0);
          float a = max(e.r, max(e.g, e.b));
          return half4(half3(e), half(a));
        }
        half4 paint(float3 c, float a) {
          a = clamp(a, 0.0, 1.0);
          return half4(half3(clamp(c, 0.0, 1.0) * a), half(a));
        }
        """

    // ================================================================ face (FACE_ANIM)
    // uScan: scanning level, uAux: monotonic scan phase (fract / sin), uP: success progress.

    /** scan_line: face frame corners under the camera with a scan line; success: check. */
    const val FACE_SCAN_LINE =
        PRELUDE +
            """
            half4 main(float2 p) {
              float k = clamp(uP, 0.0, 1.2);
              float2 c = uOrigin + float2(0.0, 104.0 * uDp);
              float sc = 1.0 - 0.14 * k;
              float2 hs = float2(58.0, 70.0) * uDp * sc;
              float2 q = p - c;
              float sd = sdBox(q, hs, 24.0 * uDp * sc);
              float outline = smoothstep(2.4 * uDp, 0.9 * uDp, abs(sd));
              float corner = smoothstep(hs.x * 0.35, hs.x * 0.5, abs(q.x))
                  * smoothstep(hs.y * 0.4, hs.y * 0.55, abs(q.y));
              float br = outline * max(corner, 0.10 * (1.0 - k));
              float lineY = hs.y * sin(uAux * TAU) * 0.82;
              float dy = (q.y - lineY) / (1.6 * uDp);
              float inside = smoothstep(0.0, -6.0 * uDp, sd);
              float line = exp(-dy * dy) * inside * uScan * (1.0 - clamp(k, 0.0, 1.0));
              float wash = exp(-abs(q.y - lineY) / (18.0 * uDp)) * inside * uScan * 0.12;
              float chk = checkMark(q, 26.0 * uDp, 3.0 * uDp) * smoothstep(0.45, 0.9, k);
              float3 col = mix(uC1.rgb, uC2.rgb, clamp(k * 1.6, 0.0, 1.0));
              float3 e = col * (br * (0.75 + 0.25 * uScan) + wash) + float3(1.0) * (line * 0.8 + chk);
              return glow(e * uFade);
            }
            """

    /** ring_sweep: a comet arc circles the camera while scanning; success closes and bursts it. */
    const val FACE_RING_SWEEP =
        PRELUDE +
            """
            half4 main(float2 p) {
              float2 d = p - uOrigin;
              float r = length(d);
              float k = clamp(uP, 0.0, 1.0);
              float R = uSize + 11.0 * uDp + 46.0 * uDp * uP;
              float t = clock01(d);
              float lag = fract(fract(uAux) - t);
              float comet = exp(-lag * 5.5) * uScan * (1.0 - k);
              float ringM = smoothstep(2.4 * uDp, 0.9 * uDp, abs(r - R));
              float full = smoothstep(0.0, 0.35, k) * (1.0 - smoothstep(0.55, 1.0, k));
              float3 col = mix(uC1.rgb, uC2.rgb, clamp(k * 2.0, 0.0, 1.0));
              float halo = band(r, R, 9.0 * uDp) * 0.35 * (comet + full);
              float3 e = col * (ringM * (comet + 0.12 * uScan + full) + halo);
              return glow(e * uFade);
            }
            """

    /** glow_pulse: the camera breathes light while scanning; success washes down the top edge. */
    const val FACE_GLOW_PULSE =
        PRELUDE +
            """
            half4 main(float2 p) {
              float2 d = p - uOrigin;
              float r = length(d);
              float k = clamp(uP, 0.0, 1.0);
              float breath = 0.5 + 0.5 * sin(uAux * TAU);
              float hr = uSize + (16.0 + 8.0 * breath) * uDp;
              float halo = exp(-r * r / (hr * hr)) * uScan * (0.35 + 0.45 * breath);
              float ring = band(r, hr * 0.9, 1.6 * uDp) * uScan * 0.5;
              float spreadY = 24.0 * uDp + 300.0 * uDp * k;
              float spreadX = 60.0 * uDp + uRes.x * k;
              float wash = exp(-(p.y * p.y) / (spreadY * spreadY)) * exp(-(d.x * d.x) / (spreadX * spreadX))
                  * smoothstep(0.0, 0.2, k) * (1.0 - k * 0.6);
              float3 e = uC1.rgb * (halo + ring) + mix(uC1.rgb, float3(1.0), 0.35) * wash * 0.7;
              return glow(e * uFade);
            }
            """

    /** particles: light motes stream into the camera while scanning and burst out on success. */
    const val FACE_PARTICLES =
        PRELUDE +
            """
            half4 main(float2 p) {
              float2 d = p - uOrigin;
              float a = atan(d.y, d.x);
              float k = clamp(uP, 0.0, 1.2);
              float3 e = float3(0.0);
              for (int i = 0; i < 2; i++) {
                float fi = float(i);
                float n = 20.0 + fi * 10.0;
                float sct = floor((a / TAU + 0.5) * n);
                float h = hash1(float2(sct, fi * 5.0 + 2.0));
                float ang = (sct + 0.5 + (h - 0.5) * 0.6) / n * TAU - PI;
                float inR = uSize + 70.0 * uDp * (1.0 - fract(uAux * (0.8 + 0.4 * h) + h));
                float outR = uSize + (40.0 + 260.0 * h) * uDp * k;
                float pr = mix(inR, outR, smoothstep(0.0, 0.25, k));
                float2 pp = uOrigin + float2(cos(ang), sin(ang)) * pr;
                float sz = (1.0 + 1.6 * h) * uDp;
                float dd = length(p - pp);
                float vis = mix(uScan, 1.0 - clamp(k, 0.0, 1.0), smoothstep(0.0, 0.25, k));
                float pd = (smoothstep(sz, sz * 0.2, dd) + 0.3 * exp(-dd * dd / (sz * sz * 8.0))) * vis;
                e += mix(uC1.rgb, uC2.rgb, h) * pd;
              }
              float core = exp(-dot(d, d) / ((uSize + 6.0 * uDp) * (uSize + 6.0 * uDp))) * uScan * 0.4;
              e += uC1.rgb * core;
              return glow(e * uFade);
            }
            """

    /** lock_morph: a padlock under the camera; its shackle springs open on success. */
    const val FACE_LOCK_MORPH =
        PRELUDE +
            """
            half4 main(float2 p) {
              float k = clamp(uP, 0.0, 1.2);
              float2 c = uOrigin + float2(0.0, 62.0 * uDp);
              float2 q = p - c;
              float body = sdBox(q - float2(0.0, 6.0 * uDp), float2(12.0, 9.5) * uDp, 3.5 * uDp);
              // shackle: a U outline, lifted and turned open around its left leg
              float lift = 5.0 * uDp * k;
              float2 pivot = float2(-6.5 * uDp, -2.0 * uDp);
              float ang = -0.55 * smoothstep(0.25, 1.0, k);
              float2 s = q - pivot - float2(0.0, -lift);
              float cs = cos(ang);
              float sn = sin(ang);
              s = float2(cs * s.x + sn * s.y, -sn * s.x + cs * s.y) + pivot;
              float u = abs(sdBox(s - float2(0.0, -6.0 * uDp), float2(6.5, 8.0) * uDp, 6.5 * uDp)) - 1.3 * uDp;
              u = max(u, s.y - 1.0 * uDp);
              float bodyM = smoothstep(uDp, 0.0, body);
              float shM = smoothstep(uDp, 0.0, u);
              float hole = smoothstep(1.6 * uDp, 0.6 * uDp, length(q - float2(0.0, 5.0 * uDp)));
              float breath = 0.5 + 0.5 * sin(uAux * TAU);
              float halo = exp(-dot(q, q) / (900.0 * uDp * uDp)) * (0.15 + 0.2 * breath) * uScan;
              float3 col = mix(float3(1.0), uC2.rgb, clamp(k * 1.5, 0.0, 1.0));
              float lockA = max(bodyM * (1.0 - hole * 0.9), shM);
              float3 e = col * lockA + uC1.rgb * halo + uC2.rgb * band(length(q), 26.0 * uDp * (1.0 + k), 3.0 * uDp) * 0.4 * k;
              return glow(e * uFade);
            }
            """

    /** iris: an iris of fine fibres around the camera breathes while scanning, dilates on success. */
    const val FACE_IRIS =
        PRELUDE +
            """
            half4 main(float2 p) {
              float2 d = p - uOrigin;
              float r = length(d);
              float a = atan(d.y, d.x);
              float k = clamp(uP, 0.0, 1.0);
              float breath = 0.5 + 0.5 * sin(uAux * TAU);
              float R2 = uSize + 30.0 * uDp + 16.0 * uDp * k;
              float R1 = mix(uSize + 4.0 * uDp + 3.0 * uDp * breath, R2 - 2.0 * uDp, k * k);
              float m = smoothstep(R1 - uDp, R1 + uDp, r) * smoothstep(R2 + uDp, R2 - uDp, r);
              float fib = 0.5 + 0.5 * cos(a * 56.0 + vnoise(float2(a * 9.0, r / (3.0 * uDp))) * 5.0);
              float t = (r - R1) / max(R2 - R1, 1.0);
              float3 col = mix(uC2.rgb, uC1.rgb, clamp(t, 0.0, 1.0));
              float lvl = max(uScan, 1.0 - k) * (0.35 + 0.65 * fib) * m;
              float limbal = band(r, R2, 1.6 * uDp) * max(uScan, k) * 0.8;
              float flash = band(r, R2 + 40.0 * uDp * k, 6.0 * uDp) * k * (1.0 - k) * 2.0;
              float3 e = col * lvl * 0.75 + float3(1.0) * (limbal * 0.5 + flash * 0.6);
              return glow(e * uFade);
            }
            """

    /** island_check: the camera hole grows into a black pill with a green check, iOS style. */
    const val FACE_ISLAND_CHECK =
        PRELUDE +
            """
            half4 main(float2 p) {
              float k = clamp(uP, 0.0, 1.2);
              float hw = uSize + 26.0 * uDp * uScan + 44.0 * uDp * k;
              float hh = max(uSize, 15.0 * uDp + 3.0 * uDp * k);
              float2 q = p - uOrigin;
              float sd = sdBox(q, float2(hw, hh), hh);
              float fill = smoothstep(uDp, -uDp, sd);
              float rim = band(sd, -1.0 * uDp, 1.2 * uDp) * 0.18;
              float2 cq = q - float2(hw - hh, 0.0);
              float chk = checkMark(cq, 9.0 * uDp, 2.2 * uDp) * smoothstep(0.5, 0.9, k);
              float breath = 0.5 + 0.5 * sin(uAux * TAU);
              float dots = 0.0;
              for (int i = 0; i < 3; i++) {
                float fi = float(i);
                float2 dc = q - float2(-hw + hh + fi * 9.0 * uDp, 0.0);
                float on = 0.35 + 0.65 * (0.5 + 0.5 * sin(uAux * TAU - fi * 1.2));
                dots += smoothstep(2.4 * uDp, 1.2 * uDp, length(dc)) * on;
              }
              dots *= uScan * (1.0 - clamp(k * 2.0, 0.0, 1.0)) * step(uSize * 2.2, hw);
              float3 col = uC2.rgb * chk + uC1.rgb * dots + float3(rim);
              return paint(col, max(fill, rim) * uFade);
            }
            """
}
