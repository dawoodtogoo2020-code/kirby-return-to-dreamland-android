// SPDX-License-Identifier: GPL-2.0-or-later
// CRT Consumer Curved — classic curved glass CRT TV with shadow mask & warm phosphor glow.

float2 curveCRT(float2 uv)
{
    float2 c = uv * 2.0 - 1.0;
    float2 off = abs(c.yx) / float2(4.6, 4.0);
    c = c + c * off * off;
    return c * 0.5 + 0.5;
}

void main()
{
    float2 uv = curveCRT(GetCoordinates());
    if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0)
    {
        SetOutput(float4(0.0, 0.0, 0.0, 1.0));
        return;
    }

    float2 invRes = GetInvResolution();
    // Slight horizontal TV composite softness + chromatic fringe
    float3 cL = SampleLocation(uv - float2(invRes.x * 0.75, 0.0)).rgb;
    float3 cC = SampleLocation(uv).rgb;
    float3 cR = SampleLocation(uv + float2(invRes.x * 0.75, 0.0)).rgb;
    float3 col = float3(
        cL.r * 0.25 + cC.r * 0.60 + cR.r * 0.15,
        cL.g * 0.15 + cC.g * 0.70 + cR.g * 0.15,
        cL.b * 0.15 + cC.b * 0.60 + cR.b * 0.25
    );

    // Shadow-mask dot pattern + 480i/p scanlines
    float luma = dot(col, float3(0.299, 0.587, 0.114));
    float scan = sin(uv.y * 448.0 * 3.14159265);
    scan = scan * scan;
    col *= 1.0 - mix(0.30, 0.12, luma) * (1.0 - scan);

    float2 pos = floor(GetCoordinates() * GetResolution());
    float dotMask = mod(pos.x + mod(pos.y, 2.0) * 1.5, 3.0);
    float3 mask = float3(
        dotMask < 1.0 ? 1.07 : 0.93,
        (dotMask >= 1.0 && dotMask < 2.0) ? 1.07 : 0.93,
        dotMask >= 2.0 ? 1.07 : 0.93
    );
    col *= mask;

    // Warm CRT white point + rounded glass bezel falloff
    col *= float3(1.13, 1.09, 1.04);
    float2 d = abs(uv * 2.0 - 1.0);
    float corner = smoothstep(1.0, 0.93, max(d.x, d.y));
    float2 vig = uv * (1.0 - uv);
    float edge = clamp(pow(vig.x * vig.y * 14.0, 0.22), 0.0, 1.0);
    col *= corner * mix(0.75, 1.0, edge);

    SetOutput(float4(clamp(col, 0.0, 1.0), 1.0));
}
