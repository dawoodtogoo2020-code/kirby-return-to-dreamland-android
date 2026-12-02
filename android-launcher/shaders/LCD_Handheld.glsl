// SPDX-License-Identifier: GPL-2.0-or-later
// LCD Handheld — subtle crisp handheld pixel grid with clean color balance.

void main()
{
    float2 uv = GetCoordinates();
    float3 col = SampleLocation(uv).rgb;

    float2 grid = abs(sin(uv * float2(640.0, 480.0) * 3.14159265));
    float line = smoothstep(0.0, 0.22, grid.x) * smoothstep(0.0, 0.22, grid.y);
    col *= mix(0.84, 1.08, line);

    SetOutput(float4(clamp(col, 0.0, 1.0), 1.0));
}
