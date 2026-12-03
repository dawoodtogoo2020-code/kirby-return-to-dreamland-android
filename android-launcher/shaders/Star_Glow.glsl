// SPDX-License-Identifier: GPL-2.0-or-later
// A soft halo around bright highlights, sampled in screen-relative units.
float3 Highlight(float2 uv)
{
    float3 color = SampleLocation(uv).rgb;
    float light = dot(color, float3(0.2126, 0.7152, 0.0722));
    return color * smoothstep(0.64, 0.94, light);
}

void main()
{
    float2 uv = GetCoordinates();
    float2 radius = GetInvResolution() * (GetResolution().y / 150.0);
    float3 center = SampleLocation(uv).rgb;
    float3 glow = Highlight(uv + float2(radius.x, 0.0)) +
                  Highlight(uv - float2(radius.x, 0.0)) +
                  Highlight(uv + float2(0.0, radius.y)) +
                  Highlight(uv - float2(0.0, radius.y));
    float2 diagonal = radius * 1.45;
    glow += 0.6 * (Highlight(uv + diagonal) + Highlight(uv - diagonal) +
                   Highlight(uv + float2(diagonal.x, -diagonal.y)) +
                   Highlight(uv + float2(-diagonal.x, diagonal.y)));
    SetOutput(float4(center + (1.0 - center) * glow * (0.32 / 6.4), 1.0));
}
