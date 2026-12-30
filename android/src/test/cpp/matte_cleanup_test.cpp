#include "matte_cleanup.h"
#include <cassert>
#include <random>
#include <vector>

static void checkDistances(int width, int height, int reach, std::mt19937& random) {
    std::vector<uint8_t> label(width * height), distance(label.size());
    for (auto& pixel : label) pixel = random() % 11 == 0 ? 1 : random() % 2 * 2;
    am::MatteDistances(label.data(), distance.data(), width, height, reach);
    for (int y = 0; y < height; ++y) {
        for (int x = 0; x < width; ++x) {
            int expected = reach + 1;
            for (int row = std::max(0, y - reach); row <= std::min(height - 1, y + reach); ++row) {
                for (int col = std::max(0, x - reach); col <= std::min(width - 1, x + reach); ++col) {
                    if (label[row * width + col] != 1) continue;
                    expected = std::min(expected, std::max(std::abs(y - row), std::abs(x - col)));
                }
            }
            assert(distance[y * width + x] == expected);
        }
    }
}

int main() {
    std::mt19937 random(923);
    for (int w : {1, 2, 3, 8, 71}) for (int h : {1, 2, 5, 57})
        for (int radius : {2, 4, 8, 16}) checkDistances(w, h, radius, random);

    // A weak fringe around a strong 4x4 component, plus one isolated speck.
    constexpr int w = 1024, h = 20;
    std::vector<float> mask(w * h, .10f);
    for (int y = 5; y <= 8; ++y) for (int x = 10; x <= 13; ++x) mask[y * w + x] = .6f;
    mask.back() = .95f;
    am::CleanMatte(mask.data(), w, h);
    for (int y = 0; y < h; ++y) for (int x = 0; x < w; ++x) {
        const int d = std::max({0, 10 - x, x - 13, 5 - y, y - 8});
        const float t = (8 - d) / 4.0f;
        const float expected = d == 0 ? .6f : d <= 4 ? .10f : d >= 8 ? 0.f : .10f * (t * t * (3 - 2 * t));
        assert(mask[y * w + x] == expected);
    }
    std::vector<float> small(15, .7f);
    am::CleanMatte(small.data(), 3, 5);
    assert(small == std::vector<float>(15, .7f));
}
