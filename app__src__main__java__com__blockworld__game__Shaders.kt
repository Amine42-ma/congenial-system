package com.blockworld.game

import android.opengl.GLES20
import android.util.Log

/** A compiled and linked shader program. Attribute locations follow the order of [attribs]. */
class Prog(vs: String, fs: String, attribs: Array<String>) {
    val id: Int
    private val cache = HashMap<String, Int>()

    init {
        val v = compile(GLES20.GL_VERTEX_SHADER, vs)
        val f = compile(GLES20.GL_FRAGMENT_SHADER, fs)
        var p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, v)
        GLES20.glAttachShader(p, f)
        for (i in attribs.indices) GLES20.glBindAttribLocation(p, i, attribs[i])
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            Log.e("BlockWorld", "link error: " + GLES20.glGetProgramInfoLog(p))
            GLES20.glDeleteProgram(p)
            p = 0
        }
        id = p
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) Log.e("BlockWorld", "shader error: " + GLES20.glGetShaderInfoLog(s))
        return s
    }

    fun u(name: String): Int {
        val c = cache[name]
        if (c != null) return c
        val l = GLES20.glGetUniformLocation(id, name)
        cache[name] = l
        return l
    }
}

object Shaders {
    /** Vertex shader of the world and of the water. See VertexBuf for the vertex layout. */
    const val WORLD_VS = """
        uniform mat4 uVP;
        uniform vec3 uOff;
        uniform vec3 uCam;
        uniform float uTime;
        uniform float uScale;
        attribute vec4 aPos;
        attribute vec2 aUV;
        attribute vec4 aCol;
        attribute vec4 aLit;
        varying vec2 vUV;
        varying vec4 vCol;
        varying vec3 vLit;
        varying vec3 vWorld;
        varying float vDist;
        void main() {
            vec3 p = aPos.xyz * uScale + uOff;
            float fl = aLit.w;
            if (fl > 0.2 && fl < 0.8) {
                float w = sin(uTime * 1.9 + p.x * 0.8 + p.z * 0.6) * 0.035 + sin(uTime * 3.1 + p.z * 1.7 + p.y * 0.5) * 0.018;
                p.x += w;
                p.z += w * 0.7;
            } else if (fl >= 0.8) {
                p.y += (sin(uTime * 1.6 + p.x * 1.7) + sin(uTime * 1.3 + p.z * 1.9)) * 0.022;
            }
            vWorld = p;
            gl_Position = uVP * vec4(p, 1.0);
            vUV = aUV;
            vCol = aCol;
            vLit = aLit.xyz;
            vDist = length(p - uCam);
        }
    """

    const val WORLD_FS = """
        precision mediump float;
        uniform sampler2D uTex;
        uniform vec3 uFogColor;
        uniform float uFogStart;
        uniform float uFogEnd;
        uniform vec3 uSkyLight;
        uniform float uBright;
        varying vec2 vUV;
        varying vec4 vCol;
        varying vec3 vLit;
        varying float vDist;
        void main() {
            vec4 t = texture2D(uTex, vUV);
            if (t.a < 0.5) discard;
            vec3 alb = t.rgb * vCol.rgb * 2.0;
            float s = pow(max(vLit.x, 0.0001), 1.6);
            float b = pow(max(vLit.y, 0.0001), 1.6);
            vec3 L = uSkyLight * s + vec3(1.0, 0.74, 0.46) * b * 1.1;
            L = min(max(L, vec3(uBright)), vec3(1.25));
            vec3 col = alb * (vCol.a * vLit.z) * L;
            float f = clamp((vDist - uFogStart) / (uFogEnd - uFogStart), 0.0, 1.0);
            gl_FragColor = vec4(mix(col, uFogColor, f), 1.0);
        }
    """

    const val WATER_FS = """
        #ifdef GL_FRAGMENT_PRECISION_HIGH
        precision highp float;
        #else
        precision mediump float;
        #endif
        uniform vec3 uFogColor;
        uniform float uFogStart;
        uniform float uFogEnd;
        uniform vec3 uSkyLight;
        uniform vec3 uSkyRefl;
        uniform vec3 uCamF;
        uniform float uBright;
        uniform float uTimeF;
        varying vec3 vLit;
        varying vec3 vWorld;
        varying float vDist;
        void main() {
            vec3 V = normalize(uCamF - vWorld);
            float up = abs(V.y);
            float r1 = sin(vWorld.x * 1.9 + uTimeF * 1.2) * sin(vWorld.z * 2.3 - uTimeF * 0.9);
            float r2 = sin((vWorld.x + vWorld.z) * 4.1 + uTimeF * 2.2) * 0.5;
            float r = clamp((r1 + r2) * 0.5 + 0.5, 0.0, 1.0);
            vec3 deep = vec3(0.07, 0.26, 0.48);
            vec3 shallow = vec3(0.16, 0.50, 0.62);
            vec3 col = mix(deep, shallow, r);
            float fres = pow(1.0 - up, 3.0);
            col = mix(col, uSkyRefl, fres * 0.65);
            float glint = smoothstep(0.72, 0.95, r1 * 0.5 + 0.5 + r2 * 0.25) * vLit.z;
            float s = pow(max(vLit.x, 0.0001), 1.6);
            float b = pow(max(vLit.y, 0.0001), 1.6);
            vec3 L = uSkyLight * s + vec3(1.0, 0.74, 0.46) * b * 1.1;
            L = min(max(L, vec3(uBright)), vec3(1.25));
            col = col * mix(0.8, 1.0, vLit.z) * L + glint * 0.35 * uSkyLight * s;
            float f = clamp((vDist - uFogStart) / (uFogEnd - uFogStart), 0.0, 1.0);
            float a = mix(0.62, 0.92, fres);
            gl_FragColor = vec4(mix(col, uFogColor, f), mix(a, 1.0, f));
        }
    """

    const val SKY_VS = """
        attribute vec2 aPos;
        varying vec2 vNdc;
        void main() {
            vNdc = aPos;
            gl_Position = vec4(aPos, 1.0, 1.0);
        }
    """

    const val SKY_FS = """
        #ifdef GL_FRAGMENT_PRECISION_HIGH
        precision highp float;
        #else
        precision mediump float;
        #endif
        uniform mat4 uInvVP;
        uniform vec3 uCam;
        uniform vec3 uSunDir;
        uniform vec3 uHorizon;
        uniform vec3 uZenith;
        uniform vec3 uCloudCol;
        uniform vec2 uCloud;
        uniform float uCloudH;
        uniform float uNight;
        uniform float uTime;
        varying vec2 vNdc;

        float hash21(vec2 p) {
            return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
        }
        float vnoise(vec2 p) {
            vec2 i = floor(p);
            vec2 f = fract(p);
            f = f * f * (3.0 - 2.0 * f);
            float a = hash21(i);
            float b = hash21(i + vec2(1.0, 0.0));
            float c = hash21(i + vec2(0.0, 1.0));
            float d = hash21(i + vec2(1.0, 1.0));
            return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
        }
        void main() {
            vec4 wp = uInvVP * vec4(vNdc, 1.0, 1.0);
            vec3 dir = normalize(wp.xyz / wp.w - uCam);
            float h = dir.y;
            vec3 col = mix(uHorizon, uZenith, pow(clamp(h, 0.0, 1.0), 0.5));
            if (h < 0.0) col = mix(uHorizon, uHorizon * 0.8, clamp(-h * 4.0, 0.0, 1.0));
            float above = smoothstep(-0.03, 0.03, h);

            float day = 1.0 - uNight;
            float sd = dot(dir, uSunDir);
            col += vec3(1.0, 0.72, 0.42) * pow(max(sd, 0.0), 22.0) * 0.38 * day;
            col += vec3(1.0, 0.85, 0.6) * pow(max(sd, 0.0), 6.0) * 0.10 * day;
            float sun = smoothstep(0.99935, 0.99975, sd) * above;
            col = mix(col, vec3(1.0, 0.97, 0.85), sun);

            float md = dot(dir, -uSunDir);
            col += vec3(0.5, 0.6, 0.9) * pow(max(md, 0.0), 40.0) * 0.18 * uNight;
            float moon = smoothstep(0.9990, 0.9994, md) * above;
            float crater = 0.85 + 0.15 * hash21(floor(dir.xz * 400.0));
            col = mix(col, vec3(0.88, 0.92, 1.0) * crater, moon);

            vec3 cell = floor(dir * 110.0);
            float hs = fract(sin(dot(cell, vec3(12.9898, 78.233, 37.719))) * 43758.5453);
            float star = step(0.9965, hs) * smoothstep(0.02, 0.25, h) * uNight;
            star *= 0.6 + 0.4 * sin(uTime * 3.0 + hs * 90.0);
            col += vec3(star);

            if (h > 0.01) {
                float t = (uCloudH - uCam.y) / h;
                vec2 uv = dir.xz * t * 0.012 + uCloud;
                float n = vnoise(uv) * 0.55 + vnoise(uv * 2.3 + 7.1) * 0.3 + vnoise(uv * 5.1 + 3.3) * 0.15;
                float dens = smoothstep(0.50, 0.68, n);
                float fade = smoothstep(0.015, 0.16, h);
                vec3 cc = uCloudCol * (0.72 + 0.28 * (1.0 - smoothstep(0.50, 0.85, n)));
                col = mix(col, cc, dens * fade * 0.92);
            }
            gl_FragColor = vec4(col, 1.0);
        }
    """

    /**
     * Skinned dinosaurs. Attributes: aPos, aNor (normalized short), aUV, aBone (4 bone numbers), aW (4 weights).
     * uBone holds 3 rows (R row + translation) per bone. uPos/uRot/uSc place the creature (yaw as cos, sin).
     */
    const val SKIN_VS = """
        uniform mat4 uVP;
        uniform vec3 uOff;
        uniform vec3 uPos;
        uniform vec2 uRot;
        uniform float uSc;
        uniform vec3 uCam;
        uniform vec4 uBone[72];
        attribute vec3 aPos;
        attribute vec3 aNor;
        attribute vec2 aUV;
        attribute vec4 aBone;
        attribute vec4 aW;
        varying vec2 vUV;
        varying vec3 vN;
        varying float vDist;
        void main() {
            vec4 p4 = vec4(aPos, 1.0);
            vec3 p = vec3(0.0);
            vec3 n = vec3(0.0);
            for (int k = 0; k < 4; k++) {
                float w = aW[k];
                if (w > 0.0) {
                    int b = int(aBone[k] + 0.5) * 3;
                    vec4 r0 = uBone[b];
                    vec4 r1 = uBone[b + 1];
                    vec4 r2 = uBone[b + 2];
                    p += w * vec3(dot(r0, p4), dot(r1, p4), dot(r2, p4));
                    n += w * vec3(dot(r0.xyz, aNor), dot(r1.xyz, aNor), dot(r2.xyz, aNor));
                }
            }
            p *= uSc;
            float c = uRot.x;
            float s = uRot.y;
            vec3 wp = vec3(p.x * c - p.z * s, p.y, p.x * s + p.z * c) + uPos + uOff;
            vN = vec3(n.x * c - n.z * s, n.y, n.x * s + n.z * c);
            vUV = aUV;
            vDist = length(wp - uCam);
            gl_Position = uVP * vec4(wp, 1.0);
        }
    """

    const val SKIN_FS = """
        precision mediump float;
        uniform sampler2D uTex;
        uniform vec3 uFogColor;
        uniform float uFogStart;
        uniform float uFogEnd;
        uniform vec3 uSkyLight;
        uniform float uBright;
        uniform vec3 uSun;
        uniform vec3 uTint;
        uniform vec2 uLit;
        varying vec2 vUV;
        varying vec3 vN;
        varying float vDist;
        void main() {
            vec3 alb = texture2D(uTex, vUV).rgb * uTint;
            vec3 n = normalize(vN);
            float s = pow(max(uLit.x, 0.0001), 1.6);
            float b = pow(max(uLit.y, 0.0001), 1.6);
            float dif = max(dot(n, uSun), 0.0);
            float hemi = mix(0.72, 1.0, n.y * 0.5 + 0.5);
            vec3 L = uSkyLight * s * (0.62 + 0.5 * dif) * hemi + vec3(1.0, 0.74, 0.46) * b * 1.1;
            L = min(max(L, vec3(uBright)), vec3(1.25));
            vec3 col = alb * L;
            float f = clamp((vDist - uFogStart) / (uFogEnd - uFogStart), 0.0, 1.0);
            gl_FragColor = vec4(mix(col, uFogColor, f), 1.0);
        }
    """

    const val FLAT_VS = """
        uniform mat4 uVP;
        attribute vec3 aPos;
        void main() {
            gl_Position = uVP * vec4(aPos, 1.0);
        }
    """

    const val FLAT_FS = """
        precision mediump float;
        uniform vec4 uColor;
        void main() {
            gl_FragColor = uColor;
        }
    """
}
