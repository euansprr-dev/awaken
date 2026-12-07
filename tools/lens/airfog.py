#!/usr/bin/env python3
"""Holds the Air's fog colour to its lean form (SPEC §22 "One air to the horizon"). Far Sight's land takes its fog's colour
from a cheaper airFog (lens_air.glsl, AIR_FOG_LEAN) that has to be the composite's to the eye, or there is a line where the
real chunks end. This compiles the shader's own text twice as C++ (clang's vectors have GLSL's swizzles), once with the
define and once without, and runs the two over the sun's heights, the rain, lands with a sky of their own and every way to
look. Fails if they differ by a twentieth of a display step. Run from anywhere after changing airSky or airFog."""
import re, subprocess, sys, tempfile
from pathlib import Path

INC = Path(__file__).resolve().parents[2] / "src/main/resources/assets/awaken/shaders/include"
LIMIT = 0.05 / 255

SHIM = r"""
#include <cstdio>
#include <cstdlib>
typedef float vec2 __attribute__((ext_vector_type(2)));
typedef float vec3 __attribute__((ext_vector_type(3)));
typedef float vec4 __attribute__((ext_vector_type(4)));
static vec2 mk2(float a) { vec2 v = {a, a}; return v; }
static vec2 mk2(float a, float b) { vec2 v = {a, b}; return v; }
static vec3 mk3(float a) { vec3 v = {a, a, a}; return v; }
static vec3 mk3(float a, float b, float c) { vec3 v = {a, b, c}; return v; }
static vec4 mk4(float a, float b, float c, float d) { vec4 v = {a, b, c, d}; return v; }
static vec4 mk4(vec3 a, float d) { vec4 v = {a.x, a.y, a.z, d}; return v; }
static float g_max(float a, float b) { return a > b ? a : b; }
static float g_min(float a, float b) { return a < b ? a : b; }
static float g_abs(float a) { return __builtin_fabsf(a); }
static float g_clamp(float x, float a, float b) { return g_min(g_max(x, a), b); }
static float g_pow(float a, float b) { return __builtin_powf(a, b); }
static float g_exp(float a) { return __builtin_expf(a); }
static float g_exp2(float a) { return __builtin_exp2f(a); }
static float g_log2(float a) { return __builtin_log2f(a); }
static float g_sqrt(float a) { return __builtin_sqrtf(a); }
static float inversesqrt(float a) { return 1.0f / __builtin_sqrtf(a); }
static float smoothstep(float a, float b, float x) { float t = g_clamp((x - a) / (b - a), 0.0f, 1.0f); return t * t * (3.0f - 2.0f * t); }
static float dot(vec2 a, vec2 b) { return a.x * b.x + a.y * b.y; }
static float dot(vec3 a, vec3 b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
static float mix(float a, float b, float t) { return a * (1.0f - t) + b * t; }
static vec3 mix(vec3 a, vec3 b, float t) { return a * (1.0f - t) + b * t; }
template <class V> static float length(V v) { return g_sqrt(dot(v, v)); }
template <class V> static V normalize(V v) { return v / length(v); }
static vec4 frame[64];
static vec4 F(int i) { return frame[i]; }
#define vec2(...) mk2(__VA_ARGS__)
#define vec3(...) mk3(__VA_ARGS__)
#define vec4(...) mk4(__VA_ARGS__)
#define max g_max
#define min g_min
#define abs g_abs
#define clamp g_clamp
#define pow g_pow
#define exp g_exp
#define exp2 g_exp2
#define log2 g_log2
#define sqrt g_sqrt
"""

MAIN = r"""
int main() {
    float worst = 0.0f; double sum = 0.0; long n = 0;
    for (int sy = -50; sy <= 50; sy++) for (int rain = 0; rain <= 4; rain++) for (int own = 0; own <= 2; own++) {
        float y = sy / 50.0f, r = __builtin_sqrtf(g_max(1.0f - y * y, 0.0f));
        vec3 sun = vec3(r * 0.8f, y, r * 0.6f);
        frame[23] = vec4(0.42f, 0.18f, 0.55f, 0.0f);
        frame[24] = vec4(0.0f, 0.0f, 0.0f, 0.75f); frame[25] = vec4(0.0f, 0.0f, 0.0f, 0.35f); frame[26] = vec4(0.0f, 0.0f, 0.0f, 0.2f);
        frame[27] = vec4(0.0f, 0.0f, 0.0f, own * 0.5f);
        for (int a = 0; a < 72; a++) for (int e = -44; e <= 44; e++) {
            float az = a * 0.0872665f, up = e * 0.0349066f, ce = __builtin_cosf(up);
            vec3 dir = vec3(ce * __builtin_cosf(az), __builtin_sinf(up), ce * __builtin_sinf(az));
            vec3 p = full::airFog(dir, sun, rain * 0.25f);
            // (Far Sight gives the whole way to the point, in blocks)
            vec3 q = lean::airFog(dir * (200.0f + 97.0f * a), sun, rain * 0.25f);
            for (int k = 0; k < 3; k++) {
                float d = g_abs(p[k] - q[k]);
                if (!(d <= worst)) worst = d;
                sum += d; n++;
            }
        }
    }
    printf("%ld %g %g\n", n, worst, sum / n);
}
"""


def text(name):
    return re.sub(r'#include\s*<awaken:([^>]+)>', lambda m: text(m.group(1)), (INC / name).read_text())


def form(name, lean):
    s = text("lens_air.glsl")
    # up to what lays it: the noise and the high haze after it aren't part of this
    s = s[:s.index("float airHash(")]
    s = re.sub(r'(?<![\w.])(\d+\.\d+(?:e-?\d+)?)(?![\w.])', r'\1f', s)
    return f"{'#define' if lean else '#undef'} AIR_FOG_LEAN\nnamespace {name} {{\n{s}\n}}\n"


with tempfile.TemporaryDirectory() as tmp:
    src, out = Path(tmp) / "airfog.cpp", Path(tmp) / "airfog"
    src.write_text(SHIM + form("full", False) + form("lean", True) + MAIN)
    subprocess.run(["clang++", "-std=c++17", "-O1", "-w", "-o", out, src], check=True)
    n, worst, mean = subprocess.run([out], check=True, capture_output=True, text=True).stdout.split()
worst, mean = float(worst), float(mean)
print(f"{int(n):,} colours: the lean fog differs by {worst * 255:.5f} of a display step at most, {mean * 255:.6f} on average")
if not worst < LIMIT:
    sys.exit("the lean airFog (lens_air.glsl, AIR_FOG_LEAN) no longer follows airSky")
