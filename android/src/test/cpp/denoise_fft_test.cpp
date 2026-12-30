#include "denoise_fft.h"
#include <cassert>

int main() {
    constexpr int hop = 480;
    am::DenoiseFft<hop> fft;
    assert(fft.ready());
    std::array<float, hop> input{}, output{}, previous{};
    for (int block = 0; block < 6; ++block) {
        for (int i = 0; i < hop; ++i) {
            input[i] = block < 4 ? ((i * 73 + block * 27) % 201 - 100) / 101.f : 0.f;
        }
        const auto* bins = fft.forward(input.data());
        for (int f = 0; f <= hop; ++f) fft.setBin(f, bins[f].r, bins[f].i);
        fft.inverse(output.data());
        for (int i = 0; i < hop; ++i) {
            assert(std::abs(output[i] - previous[i]) < 1e-5f);
        }
        previous = input;
    }
}
