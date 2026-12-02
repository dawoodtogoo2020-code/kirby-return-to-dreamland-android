// SPDX-License-Identifier: GPL-2.0-or-later
// CRT Trinitron (PVM / Aperture Grille) — lightweight Vulkan/GLES CRT shader.

float2 curveUV(float2 uv)
{
    float2 c = uv * 2.0 - 1.0;
    float2 off = abs(c.yx) / float2(6.5, 5.5);
    c = c + c * off * off;
    return c * 0.5 + 0.5;
}

void main()
{
    float2 uv = curveUV(GetCoordinates());
    if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0)
    {
        SetOutput(float4(0.0, 0.0, 0.0, 1.0));
        return;
    }

    float2 invRes = GetInvResolution();
    // Subtle RGB beam convergence + horizontal soft glow
    float r = SampleLocation(uv + float2(invRes.x * 0.35, 0.0)).r;
    float g = SampleLocation(uv).g;
    float b = SampleLocation(uv - float2(invRes.x * 0.35, 0.0)).b;
    float3 col = float3(r, g, b);

    // Subtle halation from vertical neighbours
    float3 glow = 0.5 * (SampleLocation(uv + float2(0.0, invRes.y)).rgb +
                         SampleLocation(uv - float2(0.0, invRes.y)).rgb);
    col = mix(col, max(col, glow), 0.16);

    // Smooth 480-line Trinitron scanlines (beam width expands on bright pixels)
    float luma = dot(col, float3(0.299, 0.587, 0.114));
    float scan = sin(uv.y * 480.0 * 3.14159265);
    scan = scan * scan;
    float scanDepth = mix(0.26, 0.10, luma);
    col *= 1.0 - scanDepth * (1.0 - scan);

    // Fine aperture-grille phosphor stripes
    float px = floor(GetCoordinates().x * GetResolution().x);
    float triad = mod(px, 3.0);
    float3 mask = float3(
        triad < 1.0 ? 1.08 : 0.94,
        (triad >= 1.0 && triad < 2.0) ? 1.08 : 0.94,
        triad >= 2.0 ? 1.08 : 0.94
    );
    col *= mask;

    // Gentle CRT corner vignette & OLED luminance compensation
    float2 vig = uv * (1.0 - uv);
    float edge = clamp(pow(vig.x * vig.y * 18.0, 0.16), 0.0, 1.0);
    col *= 1.12 * mix(0.84, 1.0, edge);

    SetOutput(float4(clamp(col, 0.0, 1.0), 1.0));
}
