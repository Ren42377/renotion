#include "dpdfnet.h"

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstring>
#include <string>
#include <vector>

#include "allocator.h"
#include "datareader.h"
#include "net.h"

#include "../denoise_fft.h"

namespace dpdfnet {
namespace {

constexpr int kFft = kHop * 2;
constexpr int kBins = kFft / 2 + 1;
constexpr int kDf = 96;
constexpr int kOrder = 5;
constexpr int kState = 45860;
constexpr int kNorms = kBins + kDf;

class Weights : public ncnn::DataReader {
public:
    explicit Weights(const std::vector<std::uint8_t>& data) : data_(data) {}
    std::size_t read(void* buf, std::size_t size) const override {
        if (size > data_.size() - at_) return 0;
        std::memcpy(buf, data_.data() + at_, size);
        at_ += size;
        return size;
    }
    std::size_t reference(std::size_t size, const void** buf) const override {
        if (size > data_.size() - at_) return 0;
        *buf = data_.data() + at_;
        at_ += size;
        return size;
    }
    bool done() const { return at_ == data_.size(); }

private:
    const std::vector<std::uint8_t>& data_;
    mutable std::size_t at_ = 0;
};

}

struct Model {
    std::vector<std::uint8_t> weights;
    ncnn::Net net;
    std::vector<float> init = std::vector<float>(kNorms);
};

struct State {
    std::shared_ptr<const Model> model;
    ncnn::UnlockedPoolAllocator blobs, work;
    am::DenoiseFft<kHop> fft;
    std::vector<float> state = std::vector<float>(kState);
    std::vector<float> delayed = std::vector<float>(3 * 2 * kBins);
    std::vector<float> coefs = std::vector<float>(3 * kOrder * kDf * 2);
    std::vector<float> history = std::vector<float>(kOrder * 2 * kBins);

};

namespace {

std::unique_ptr<State> Start(std::shared_ptr<const Model> model) {
    auto s = std::make_unique<State>();
    s->blobs.set_size_compare_ratio(0.f);
    s->work.set_size_compare_ratio(0.f);
    std::copy(model->init.begin(), model->init.end(), s->state.begin());
    s->model = std::move(model);
    if (!s->fft.ready()) return nullptr;
    return s;
}

}

std::unique_ptr<Denoiser> Denoiser::Load(const char* param, std::size_t paramSize, std::vector<std::uint8_t> weights, int threads) {
    auto m = std::make_shared<Model>();
    m->weights = std::move(weights);
    ncnn::Option& opt = m->net.opt;
    opt.num_threads = std::max(1, threads);
    opt.lightmode = true;
    opt.use_vulkan_compute = false;
    opt.use_fp16_storage = false;
    opt.use_fp16_packed = false;
    opt.use_fp16_arithmetic = false;
    opt.use_bf16_storage = false;
    const std::string text(param, paramSize);
    if (m->net.load_param_mem(text.c_str()) != 0) return nullptr;
    Weights reader(m->weights);
    if (m->net.load_model(reader) != 0 || !reader.done()) return nullptr;
    {
        ncnn::Extractor ex = m->net.create_extractor();
        ncnn::Mat init;
        if (ex.extract("init", init) != 0 || init.dims != 1 || init.w != kNorms) return nullptr;
        std::copy(static_cast<const float*>(init.data), static_cast<const float*>(init.data) + kNorms, m->init.begin());
        for (float v : m->init) if (!std::isfinite(v)) return nullptr;
    }
    auto s = Start(std::move(m));
    if (!s) return nullptr;
    std::unique_ptr<Denoiser> d(new Denoiser());
    d->state_ = std::move(s);
    return d;
}

std::unique_ptr<Denoiser> Denoiser::Fork() const {
    auto s = Start(state_->model);
    if (!s) return nullptr;
    std::unique_ptr<Denoiser> d(new Denoiser());
    d->state_ = std::move(s);
    return d;
}

Denoiser::~Denoiser() = default;

void Denoiser::Process(const float* input, float* output) {
    State& s = *state_;
    const auto* spectrum = s.fft.forward(input);

    ncnn::Mat spec(2, kBins, 1);
    ncnn::Mat state(kState);
    float* x = spec.channel(0);
    for (int f = 0; f < kBins; ++f) { x[2 * f] = spectrum[f].r * kFft; x[2 * f + 1] = spectrum[f].i * kFft; }
    std::copy(s.state.begin(), s.state.end(), static_cast<float*>(state.data));
    ncnn::Mat mask, coefs, next;
    {
        ncnn::Extractor ex = s.model->net.create_extractor();
        ex.set_blob_allocator(&s.blobs);
        ex.set_workspace_allocator(&s.work);
        ex.input("in0", spec);
        ex.input("in1", state);
        if (ex.extract("out0", mask) != 0 || ex.extract("out1", coefs) != 0 || ex.extract("out2", next) != 0 ||
            mask.dims != 1 || mask.w != kBins || coefs.dims != 1 || coefs.w != kOrder * kDf * 2 || next.dims != 1 || next.w != kState) {
            std::fill(output, output + kHop, 0.0f);
            return;
        }
    }
    std::copy(static_cast<const float*>(next.data), static_cast<const float*>(next.data) + kState, s.state.begin());

    std::memmove(s.delayed.data(), s.delayed.data() + 2 * kBins, 2 * 2 * kBins * sizeof(float));
    float* newest = s.delayed.data() + 2 * 2 * kBins;
    for (int f = 0; f < kBins; ++f) { newest[2 * f] = spectrum[f].r; newest[2 * f + 1] = spectrum[f].i; }
    std::memmove(s.history.data(), s.history.data() + 2 * kBins, (kOrder - 1) * 2 * kBins * sizeof(float));
    float* masked = s.history.data() + (kOrder - 1) * 2 * kBins;
    const float* g = mask;
    for (int f = 0; f < kBins; ++f) {
        masked[2 * f] = s.delayed[2 * f] * g[f];
        masked[2 * f + 1] = s.delayed[2 * f + 1] * g[f];
    }
    const int block = kOrder * kDf * 2;
    std::memmove(s.coefs.data(), s.coefs.data() + block, 2 * block * sizeof(float));
    std::copy(static_cast<const float*>(coefs.data), static_cast<const float*>(coefs.data) + block, s.coefs.data() + 2 * block);

    const float* c = s.coefs.data();
    const float* mid = s.history.data() + 2 * 2 * kBins;
    for (int f = 0; f < kBins; ++f) {
        float re, im;
        if (f < kDf) {
            re = im = 0.0f;
            for (int n = 0; n < kOrder; ++n) {
                const float sr = s.history[n * 2 * kBins + 2 * f], si = s.history[n * 2 * kBins + 2 * f + 1];
                const float cr = c[(n * kDf + f) * 2], ci = c[(n * kDf + f) * 2 + 1];
                re += sr * cr - si * ci;
                im += sr * ci + si * cr;
            }
        } else {
            re = mid[2 * f];
            im = mid[2 * f + 1];
        }
        s.fft.setBin(f, re, im);
    }
    s.fft.inverse(output);
}

}
