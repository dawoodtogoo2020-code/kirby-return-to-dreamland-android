// SPDX-License-Identifier: GPL-2.0-or-later
// CRT Scanlines Flat — zero-curvature crisp scanlines + subtle phosphor mask for OLED handhelds.

void main()
{
    float2 uv = GetCoordinates();
    float3 col = SampleLocation(uv).rgb;

    float luma = dot(col, float3(0.299, 0.587, 0.114));
    float scan = sin(uv.y * 480.0 * 3.14159265);
    scan = scan * scan;
    float depth = mix(0.28, 0.11, luma);
    col *= 1.0 - depth * (1.0 - scan);

    // Subtle alternating phosphor subpixel tint
    float px = mod(floor(uv.x * GetResolution().x), 2.0);
    float3 mask = mix(float3(1.03, 0.97, 1.03), float3(0.97, 1.04, 0.97), px);
    col *= mask * 1.10;

    SetOutput(float4(clamp(col, 0.0, 1.0), 1.0));
}
