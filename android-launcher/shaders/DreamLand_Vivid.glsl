// SPDX-License-Identifier: GPL-2.0-or-later
// Dream Land Vivid — lightweight CAS sharpening + vibrant pastel OLED color lift.

void main()
{
    float2 uv = GetCoordinates();
    float2 px = GetInvResolution();

    float3 c = SampleLocation(uv).rgb;
    float3 n = SampleLocation(uv + float2(0.0, -px.y)).rgb;
    float3 s = SampleLocation(uv + float2(0.0,  px.y)).rgb;
    float3 w = SampleLocation(uv + float2(-px.x, 0.0)).rgb;
    float3 e = SampleLocation(uv + float2( px.x, 0.0)).rgb;

    // Contrast-adaptive sharpening (avoids ringing on Kirby outlines)
    float3 minC = min(c, min(min(n, s), min(w, e)));
    float3 maxC = max(c, max(max(n, s), max(w, e)));
    float3 avg = 0.25 * (n + s + w + e);
    float3 sharp = clamp(c + (c - avg) * 0.42, minC, maxC);

    // Gentle Dream Land vibrancy & micro-contrast
    float luma = dot(sharp, float3(0.299, 0.587, 0.114));
    float3 vivid = mix(float3(luma, luma, luma), sharp, 1.12);
    vivid = clamp((vivid - 0.5) * 1.04 + 0.5, 0.0, 1.0);

    SetOutput(float4(vivid, 1.0));
}
