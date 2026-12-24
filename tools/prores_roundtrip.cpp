#include "ffamp_prores.h"
#include <cassert>
#include <cstdio>
#include <vector>

// Run the codec synchronously. The Android build supplies the FFamp thread pool.
void absent::inParallel(int rows, const std::function<void(int, int)>& work) { work(0, rows); }

int main() {
    using namespace absent;
    constexpr int width = 64, height = 32, count = width * height;
    EncodeSpec spec{};
    spec.codec = fourcc("ap4h");
    spec.width = width;
    spec.height = height;
    spec.fps = 30;
    spec.timescale = 30;
    spec.alpha = true;
    std::string error;
    auto encoder = openProResEncoder(spec, &error);
    auto decoder = openProRes(spec.codec, &error);
    assert(encoder && decoder);
    Picture src;
    src.width = src.chromaWidth = width;
    src.height = src.chromaHeight = height;
    src.bits = 12;
    std::vector<uint16_t> planes(3 * count);
    std::vector<uint8_t> alpha(count);
    for (int c = 0; c < 3; ++c) {
        src.plane[c] = reinterpret_cast<const uint8_t*>(planes.data() + c * count);
        src.stride[c] = width * 2;
    }
    src.alpha = alpha.data();
    src.alphaStride = width;
    const int k[] = {16, 298, 459, 55, 136, 541};
    int frames = 0;
    for (int t = 0; t < 30; ++t) {
        for (int i = 0; i < count; ++i) {
            const bool red = (i + t) % 2 == 0;
            // Alternate saturated red and blue at single-pixel spacing.
            planes[i] = red ? 1001 : 509;
            planes[count+i] = red ? 1637 : 3840;
            planes[count*2+i] = red ? 3840 : 1884;
            alpha[i] = i < count/3 ? 0 : i < 2*count/3 ? 128 : 255;
        }
        bool written = encoder->encode(src, t, 1, [&](Packet&& packet) {
            assert(packet.pts == t && packet.duration == 1);
            bool decoded = decoder->decode(packet.data.data(), packet.data.size(), packet.pts, [&](const Picture& p) {
                assert(p.stamp == t && am::valid444(p, 1) && p.alpha);
                std::vector<uint8_t> pixels(count * 4);
                am::render444(p, k, 1, pixels.data(), width*4);
                for (int i = 0; i < count; ++i) {
                    const auto* px = pixels.data() + 4*i;
                    assert(std::abs(int(px[3])-alpha[i]) <= 1);
                    assert(px[0] <= px[3] && px[1] <= px[3] && px[2] <= px[3]);
                    if (!alpha[i]) assert(px[0] + px[1] + px[2] == 0);
                    if (alpha[i] == 255) {
                        const int red = (i+t) % 2 == 0 ? 0 : 2;
                        assert(px[red] > 200 && px[2-red] < 50);
                    }
                }
                assert(am::valid444(p, 2));
                am::render444(p, k, 2, pixels.data(), width*2);
                assert(pixels[3] == 0 && pixels[count-1] == 255);
                assert(pixels[count-4] > 95 && pixels[count-2] > 95);
                ++frames;
            });
            assert(decoded);
        });
        assert(written);
    }
    assert(frames == 30);
    std::puts("ProRes 4444 passed for 30 frames, full and half resolution, straight to premultiplied alpha");
}
