#pragma once

#include "include/core/SkImage.h"
#include "include/core/SkRect.h"
#include "include/core/SkShader.h"

#include <cstdint>
#include <optional>

class SkCanvas;

namespace peach_paint {

SkRect clipCssMask(SkCanvas& canvas, int slot, double x, double y, double width, double height);

struct CssMaskRaster {
    sk_sp<SkShader> shader;
    sk_sp<SkImage> image;
    SkIRect pixels{};
    double scale = 0;
};

bool rasterCssMask(int slot, double scale, CssMaskRaster& raster);
sk_sp<SkImage> rasterCssBorderArea(int slot, double scale, bool text);
sk_sp<SkImage> rasterCssBackground(int slot, double scale, bool dark);

#if defined(__ANDROID__)
// a number that is another one once the box's mask is
uint64_t cssMaskRevision(int slot);
// the mask of a box at the canvas's origin, which ends at its border box as the view it covers does
void paintCssMask(SkCanvas& canvas, int slot);

// a part of a box's style that a view takes as a picture: where it lies in the box, and a key that
// stays while the picture does
struct CssRaster {
    SkRect bounds;
    uint64_t key;
};
// a background whose layers blend or are clipped to the border, or none
std::optional<CssRaster> cssBackgroundRaster(int slot, bool dark);
void paintCssBackground(SkCanvas& canvas, int slot, bool dark);
// a border image that is loaded, or none
std::optional<CssRaster> cssBorderImageRaster(int slot);
void paintCssBorderImage(SkCanvas& canvas, int slot);
#endif

}
