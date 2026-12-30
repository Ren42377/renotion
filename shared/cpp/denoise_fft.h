#pragma once

#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>

extern "C" {
struct kiss_fft_state;
struct DenoiseComplex { float r, i; };
kiss_fft_state* rnn_fft_alloc(int nfft, void* mem, std::size_t* lenmem, int arch);
void rnn_fft_c(const kiss_fft_state* cfg, const DenoiseComplex* fin, DenoiseComplex* fout);
void rnn_ifft_c(const kiss_fft_state* cfg, const DenoiseComplex* fin, DenoiseComplex* fout);
void rnn_fft_free(const kiss_fft_state* cfg, int arch);
}

namespace am {

// Both denoisers use the same 50% overlap and synthesis window. Keep their
// history per stream, sharing only the immutable coefficients.
template<int Hop>
class DenoiseFft {
    static constexpr int Size = 2 * Hop;
    static const std::array<float, Size>& Window() {
        static const auto window = [] {
            constexpr double halfPi = 1.57079632679489661923;
            std::array<float, Size> values{};
            for (int i = 0; i < Size; ++i) {
                const double v = std::sin(halfPi * (i + 0.5) / Hop);
                values[i] = float(std::sin(halfPi * v * v));
            }
            return values;
        }();
        return window;
    }

    kiss_fft_state* plan = rnn_fft_alloc(Size, nullptr, nullptr, 0);
    std::array<float, Hop> analysis{}, synthesis{};
    std::array<DenoiseComplex, Size> in{}, out{};

public:
    DenoiseFft() = default;
    DenoiseFft(const DenoiseFft&) = delete;
    DenoiseFft& operator=(const DenoiseFft&) = delete;
    ~DenoiseFft() { if (plan) rnn_fft_free(plan, 0); }
    bool ready() const { return plan != nullptr; }

    const DenoiseComplex* forward(const float* input) {
        const auto& window = Window();
        for (int i = 0; i < Hop; ++i) {
            in[i] = {analysis[i] * window[i], 0.0f};
            in[Hop + i] = {input[i] * window[Hop + i], 0.0f};
        }
        std::copy_n(input, Hop, analysis.begin());
        rnn_fft_c(plan, in.data(), out.data());
        return out.data();
    }

    void setBin(int f, float re, float im) {
        in[f] = {re, f == 0 || f == Hop ? 0.f : im};
        if (f > 0 && f < Hop) in[Size - f] = {re, -im};
    }

    void inverse(float* output) {
        const auto& window = Window();
        rnn_ifft_c(plan, in.data(), out.data());
        for (int i = 0; i < Hop; ++i) {
            output[i] = out[i].r * window[i] + synthesis[i];
            synthesis[i] = out[Hop + i].r * window[Hop + i];
        }
    }
};

}
