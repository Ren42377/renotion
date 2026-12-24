#pragma once
#include <algorithm>
#include "soft_video.h"

namespace am {

// FFamp's generic Android path flattens the chroma planes to I420. Keep
// full resolution through the RGB conversion, especially at matte edges.
inline bool valid444(const absent::Picture& p, int step) {
    if ((step != 1 && step != 2) || p.bits != 12 || p.width < 1 || p.height < 1 ||
        p.width % step || p.height % step || p.width != p.chromaWidth ||
        p.height != p.chromaHeight || p.interleaved || p.shift != 0) return false;
    for (int c = 0; c < 3; ++c)
        if (!p.plane[c] || p.stride[c] < 2 * size_t(p.width)) return false;
    return !p.alpha || p.alphaStride >= size_t(p.width);
}

inline void render444(const absent::Picture& p, const int* k, int step, uint8_t* dst, size_t rowBytes) {
    absent::inParallel(p.height / step, [&](int from, int to) {
        for (int row = from; row < to; ++row) {
            auto* out = dst + size_t(row) * rowBytes;
            for (int x = 0; x < p.width; x += step, out += 4) {
                int red = 0, green = 0, blue = 0, mask = 0;
                for (int dy = 0; dy < step; ++dy) {
                    const size_t y = size_t(row * step + dy);
                    auto sample = [&](int plane, int pos) {
                        return int(reinterpret_cast<const uint16_t*>(p.plane[plane] + y * p.stride[plane])[pos]);
                    };
                    for (int pos = x; pos < x + step; ++pos) {
                        const int a = p.alpha ? p.alpha[y * p.alphaStride + pos] : 255;
                        const int luma = (sample(0, pos) - k[0] * 16) * k[1];
                        const int cb = sample(1, pos) - 2048, cr = sample(2, pos) - 2048;
                        auto rgba = [a](int c) { return std::clamp((c + 2048) >> 12, 0, 255) * a; };
                        red += rgba(luma + k[2] * cr);
                        green += rgba(luma - k[3] * cb - k[4] * cr);
                        blue += rgba(luma + k[5] * cb);
                        mask += a;
                    }
                }
                const int n = step * step;
                auto avg = [n](int v) { return uint8_t((v + 255 * n / 2) / (255 * n)); };
                out[0] = avg(red);
                out[1] = avg(green);
                out[2] = avg(blue);
                out[3] = uint8_t((mask + n / 2) / n);
            }
        }
    });
}

}  // namespace am
