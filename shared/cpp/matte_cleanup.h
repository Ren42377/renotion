#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <limits>
#include <memory>
#include <new>

namespace am {

// Distance to the closest kept pixel in the square neighbourhood used by
// both segmentation models. Two raster passes replace a radius scan per pixel.
inline void MatteDistances(const uint8_t* labels, uint8_t* distance, int w, int h, int limit) {
    const int far = std::min(limit + 1, 255);
    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < w; ++x) {
            const int i = y * w + x;
            if (labels[i] == 1) {
                distance[i] = 0;
                continue;
            }
            int best = far;
            if (x > 0) best = std::min(best, distance[i - 1] + 1);
            if (y > 0) {
                best = std::min(best, distance[i - w] + 1);
                if (x > 0) best = std::min(best, distance[i - w - 1] + 1);
                if (x + 1 < w) best = std::min(best, distance[i - w + 1] + 1);
            }
            distance[i] = static_cast<uint8_t>(best);
        }
    }
    for (int y = h - 1; y >= 0; --y) {
        for (int x = w - 1; x >= 0; --x) {
            const int i = y * w + x;
            int best = distance[i];
            if (best <= 1) continue;
            if (x + 1 < w) best = std::min(best, distance[i + 1] + 1);
            if (y + 1 < h) {
                best = std::min(best, distance[i + w] + 1);
                if (x > 0) best = std::min(best, distance[i + w - 1] + 1);
                if (x + 1 < w) best = std::min(best, distance[i + w + 1] + 1);
            }
            distance[i] = static_cast<uint8_t>(best);
        }
    }
}

inline void CleanMatte(float* alpha, int w, int h) {
    if (!alpha || w <= 0 || h <= 0 || w > std::numeric_limits<int>::max() / h) return;
    const int n = w * h;
    const int reach = std::max(2, int(std::lround(8.0 * std::max(w, h) / 1024.0)));
    const int inner = std::max(1, reach / 2);
    const int small = std::max(16, int(n * .0003));
    constexpr float edge = .12f, core = .6f, faint = .3f;
    // 0 is unvisited, 1 kept, 2 discarded, 3 queued.
    std::unique_ptr<uint8_t[]> labels(new (std::nothrow) uint8_t[n]());
    std::unique_ptr<int[]> queue(new (std::nothrow) int[n]);
    if (!labels || !queue) return;
    bool found = false;
    for (int seed = 0; seed < n; ++seed) {
        if (alpha[seed] < edge || labels[seed]) continue;
        int head = 0, tail = 0, strong = 0;
        float peak = 0;
        queue[tail++] = seed;
        labels[seed] = 3;
        while (head < tail) {
            const int at = queue[head++];
            if (alpha[at] >= core) ++strong;
            peak = std::max(peak, alpha[at]);
            auto visit = [&](int to) {
                if (!labels[to] && alpha[to] >= edge) {
                    labels[to] = 3;
                    queue[tail++] = to;
                }
            };
            const int x = at % w;
            if (x > 0) visit(at - 1);
            if (x + 1 < w) visit(at + 1);
            if (at >= w) visit(at - w);
            if (at < n - w) visit(at + w);
        }
        const bool keep = strong >= small || (peak >= faint && tail >= small * 8);
        found |= keep;
        for (int j = 0; j < tail; ++j) labels[queue[j]] = keep ? 1 : 2;
    }
    if (!found) return;
    queue.reset();
    std::unique_ptr<uint8_t[]> distance(new (std::nothrow) uint8_t[n]);
    if (!distance) return;
    MatteDistances(labels.get(), distance.get(), w, h, reach);
    for (int i = 0; i < n; ++i) {
        if (labels[i] == 2) alpha[i] = 0;
        else if (alpha[i] < edge) {
            if (distance[i] >= reach) alpha[i] = 0;
            else if (distance[i] > inner) {
                const float t = float(reach - distance[i]) / float(reach - inner);
                alpha[i] *= t * t * (3 - 2 * t);
            }
        }
    }
}

}
