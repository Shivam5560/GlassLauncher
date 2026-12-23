package com.shivam.glasslauncher.ui.glass

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset

/**
 * AGSL source for the liquid-glass lens. One body is compiled twice:
 *  - as a RenderEffect (`content` is the blurred backdrop of the panel), used by [GlassSurface];
 *  - as a plain paint shader with a flat `baseColor` instead of a backdrop, used by View-based
 *    glass in overlay windows (gesture pill, back-swipe bubble) where no backdrop is readable.
 *
 * Geometry: a rounded rectangle with superellipse corners (exponent `expo`), matching
 * [GlassShape]. Inside the `rim` band the backdrop is displaced towards the centre with a cubic
 * profile (flat centre, strong bend at the edge), red and blue are displaced by slightly
 * different amounts for chromatic aberration, and the edge lights up where it faces up or down,
 * most on the side `light` points to (unit vector to the light source in screen space).
 */
object LiquidGlassShader {

    private fun source(withBackdrop: Boolean): String {
        val header = if (withBackdrop) "uniform shader content;" else "uniform half4 baseColor;"
        val sample = if (withBackdrop) "content.eval(c)" else "baseColor"
        return """
$header
uniform float2 size;
uniform float radius;
uniform float expo;
uniform float rim;
uniform float refraction;
uniform float chroma;
uniform float2 light;
uniform float specular;
uniform half4 tint;
uniform float tintAmount;
uniform float brighten;
uniform float scrim; // black over the finished glass, for legible text
uniform float dim; // black over the backdrop
uniform float4 touch; // where a finger presses (px), how strongly, and how far its light reaches
uniform float peak; // the largest colour value the window can show; 1 on an ordinary one

half4 sampleAt(float2 c) { half4 s = $sample; return half4(s.rgb * (1.0 - dim), s.a); }

float sdf(float2 p) {
    float2 h = size * 0.5;
    float r = min(radius, min(h.x, h.y));
    float2 q = abs(p - h) - h + r;
    // Straight edges and the flat centre do not need superellipse powers.
    if (max(q.x, q.y) <= 0.0) { return max(q.x, q.y) - r; }
    float2 m = max(q, 0.0);
    float corner = pow(pow(m.x, expo) + pow(m.y, expo), 1.0 / expo);
    return corner + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 p) {
    float d = sdf(p);
    if (d > 1.0) { return half4(0.0); }

    float inside = max(-d, 0.0);
    float x = clamp(1.0 - inside / max(rim, 1.0), 0.0, 1.0);
    // The centre has no displacement or rim lighting. Only calculate a normal in the
    // optical rim; an analytic gradient replaces four additional SDF evaluations.
    float2 n = float2(0.0);
    if (inside < max(rim, 12.0)) {
        float2 h = size * 0.5;
        float r = min(radius, min(h.x, h.y));
        float2 q = abs(p - h) - h + r;
        float2 m = max(q, 0.0);
        if (max(m.x, m.y) > 0.0) {
            // Common factors cancel on normalization. Scale first to avoid large powers.
            m /= max(max(m.x, m.y), 0.0001);
            n = float2(pow(m.x, expo - 1.0), pow(m.y, expo - 1.0));
            n /= max(length(n), 0.0001);
        } else {
            n = q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0);
        }
        n *= sign(p - h);
    }
    float bend = refraction * x * x * x;
    float2 offset = -n * bend;

    float4 col;
    if (chroma > 0.001 && bend > 0.01) {
        float4 g = float4(sampleAt(p + offset));
        float r = float(sampleAt(p + offset * (1.0 + 0.6 * chroma)).r);
        float b = float(sampleAt(p + offset * max(1.0 - 0.6 * chroma, 0.0)).b);
        col = float4(r, g.g, b, g.a);
    } else {
        col = float4(sampleAt(p + offset));
    }

    // tint (premultiplied mix)
    float t = clamp(tintAmount, 0.0, 1.0);
    // White and black over it would grey it; iOS's glass keeps the colour of what is behind it.
    float3 grey = float3(dot(col.rgb, float3(0.2126, 0.7152, 0.0722)));
    col.rgb = clamp(grey + (col.rgb - grey) * min(1.0 / max((1.0 - t) * (1.0 - scrim), 0.01), 1.6), float3(0.0), float3(col.a));
    float3 rgb = col.rgb * (1.0 - t) + float3(tint.rgb) * t;
    float a = col.a * (1.0 - t) + t;
    rgb += brighten * 0.10 * a;
    if (touch.z > 0.0) {
        float2 away = (p - touch.xy) / touch.w;
        float d2 = dot(away, away);
        // A bright core at the fingertip in a wide, soft light.
        rgb += touch.z * (2.0 * peak - 1.0) * (0.18 * exp(-d2) + 0.24 * exp(-7.0 * d2)) * a;
    }

    // Light, measured from iOS 27's Default glass (HDR recording, dock and App Library): on the top and bottom
    // edges a white line of 3 px and a soft white glow that fades inwards, on the sides a thin, nearly black line.
    float k = specular / 0.6;
    float upDown = n.y * n.y * (0.75 + 0.30 * max(dot(n, normalize(light)), 0.0));
    float sides = n.x * n.x;
    float line = clamp((3.6 - inside) / 3.1, 0.0, 1.0) * (0.20 + 0.21 * dot(rgb, float3(0.2126, 0.7152, 0.0722)));
    float glow = (0.12 * exp(-inside / 4.5) + 0.055 * exp(-inside / 16.0)) * min(x * 4.0, 1.0);
    float hl = k * (upDown * (line + glow) + sides * 0.06 * exp(-inside / 3.0));
    rgb += hl;
    a = a + hl * (1.0 - a);
    rgb *= 1.0 - min(k, 1.0) * 0.8 * sides * (1.0 - smoothstep(0.9, 2.2, inside));
    rgb = min(rgb, float3(a * peak)) * (1.0 - scrim);
    a += (1.0 - a) * scrim;

    float coverage = clamp(0.5 - d, 0.0, 1.0);
    return half4(rgb * coverage, a * coverage);
}
"""
    }

    @Volatile private var paintBroken = false

    val isSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /**
     * Lens shader with a `content` input for RenderEffect use, or null if unsupported/failed. One for all panels:
     * compiling it takes about a millisecond, and a RenderEffect copies the uniforms when it is made. Main thread only.
     */
    val effectShader: RuntimeShader? by lazy { create(true) }

    /** The same lens to paint with, over a [Still] as its `content`. Main thread only, like [effectShader]. */
    val stillPaint: Paint? by lazy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || effectShader == null) null
        else create(true)?.let { Paint(Paint.DITHER_FLAG).apply { shader = it } }
    }

    /** Self-contained shader for Paint use (no backdrop), or null if unsupported/failed. */
    fun createPaintShader(): RuntimeShader? {
        if (!isSupported || paintBroken) return null
        return create(false).also { if (it == null) paintBroken = true }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun createApi33(withBackdrop: Boolean) = RuntimeShader(source(withBackdrop))

    private fun create(withBackdrop: Boolean): RuntimeShader? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) createApi33(withBackdrop) else null
    } catch (t: Throwable) {
        Log.w("LiquidGlass", "AGSL compile failed, falling back to blur + tint", t)
        null
    }

    /** Sets every uniform; [tint] is straight (non-premultiplied) RGB in 0..1. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun RuntimeShader.setGlassUniforms(
        width: Float,
        height: Float,
        radius: Float,
        exponent: Float,
        rim: Float,
        refraction: Float,
        chroma: Float,
        lightX: Float,
        lightY: Float,
        specular: Float,
        tintR: Float,
        tintG: Float,
        tintB: Float,
        tintAmount: Float,
        brighten: Float,
        touch: Offset = Offset.Zero,
        glow: Float = 0f,
        reach: Float = 1f,
        scrim: Float = 0f,
        dim: Float = 0f,
        peak: Float = 1f,
    ) {
        setFloatUniform("size", width, height)
        setFloatUniform("radius", radius)
        setFloatUniform("expo", exponent)
        setFloatUniform("rim", rim)
        setFloatUniform("refraction", refraction)
        setFloatUniform("chroma", chroma)
        setFloatUniform("light", lightX, lightY)
        setFloatUniform("specular", specular)
        setFloatUniform("tint", tintR, tintG, tintB, 1f)
        setFloatUniform("tintAmount", tintAmount)
        setFloatUniform("brighten", brighten)
        setFloatUniform("touch", touch.x, touch.y, glow, reach)
        setFloatUniform("scrim", scrim)
        setFloatUniform("dim", dim)
        setFloatUniform("peak", peak)
    }
}
