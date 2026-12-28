#pragma once

#include <vector>

namespace emberfrost {

struct VirtualGndConfig {
    int width = 0;
    int height = 0;
    int mask_width = 0;
    int mask_height = 0;
    float ev_sky_trim = 0.0f;    // Sky trim in EV stops (applied as 2^(ev_sky_trim))
    int guided_radius = 8;
    float guided_eps = 1e-3f;
    int feather_radius = 2;      // Soft feather radius to prevent bright ridge halos
};

// N1: Semantic Horizon-Locked Virtual GND
// Blends aligned linear RGB frames L_short (sky) and L_long (foreground) strictly in
// linear radiance space prior to N5 AgX roll-off:
//   L_gnd(x, y) = M_sky(x, y) * (L_short(x, y) * 2^(EV_sky_trim))
//               + (1.0 - M_sky(x, y)) * L_long(x, y)
std::vector<float> blend_semantic_virtual_gnd(
    const float* l_short_rgb,
    const float* l_long_rgb,
    const float* sky_mask_raw,
    const VirtualGndConfig& config,
    std::vector<float>* out_refined_sky_mask = nullptr
);

} // namespace emberfrost
