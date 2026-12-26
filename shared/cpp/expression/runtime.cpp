#include <jni.h>
#include <quickjs.h>
#include <chrono>
#include <cmath>
#include <cstring>
#include <string>
#include <vector>
#include "runtime.h"

extern "C" size_t am_rewrite(const unsigned char*, size_t, unsigned char*, size_t);
extern "C" size_t am_signal(int, const double*, double*);

namespace {
using Clock = std::chrono::steady_clock;
struct Frame {
    JNIEnv* env;
    jobject reader;
    jmethodID read;
    Clock::time_point deadline;
    int samples = 0, images = 0;
};

int interrupted(JSContext*, void* data) {
    return Clock::now() > static_cast<Frame*>(data)->deadline;
}

jbyteArray bytes(JNIEnv* env, const void* src, size_t len) {
    if (len > 2 * 1024 * 1024) return nullptr;
    auto out = env->NewByteArray(static_cast<jsize>(len));
    if (out) env->SetByteArrayRegion(out, 0, len, static_cast<const jbyte*>(src));
    return out;
}

JSValue signalValue(JSContext* ctx, JSValueConst, int argc, JSValueConst* argv, int op) {
    double a[8] = {}, out[16] = {};
    for (int i = 0; i < argc && i < 8; ++i)
        if (JS_ToFloat64(ctx, a + i, argv[i]) < 0) return JS_EXCEPTION;
    const auto count = am_signal(op, a, out);
    if (op != 2) return JS_NewFloat64(ctx, out[0]);
    JSValue result = JS_NewArray(ctx);
    if (!JS_IsException(result)) for (size_t i = 0; i < count; ++i)
        if (JS_SetPropertyUint32(ctx, result, i, JS_NewFloat64(ctx, out[i])) < 0) {
            JS_FreeValue(ctx, result);
            return JS_EXCEPTION;
        }
    return result;
}

JSValue parse(JSContext* ctx, JNIEnv* env, jbyteArray input) {
    if (!input) return JS_ThrowTypeError(ctx,"Missing sample");
    auto n = env->GetArrayLength(input);
    if (n > 8 * 1024 * 1024) return JS_ThrowRangeError(ctx,"Scene metadata limit");
    std::string s(n, '\0');
    env->GetByteArrayRegion(input,0,n,reinterpret_cast<jbyte*>(s.data()));
    return JS_ParseJSON(ctx,s.c_str(),s.size(),"<scene>");
}

// The only host capability available to expressions is a bounded read of a typed track.
JSValue readValue(JSContext* ctx, JSValueConst, int argc, JSValueConst* argv) {
    auto f = static_cast<Frame*>(JS_GetContextOpaque(ctx));
    int32_t index;
    double t;
    if ((argc != 2 && argc != 7) || JS_ToInt32(ctx,&index,argv[0]) < 0 || JS_ToFloat64(ctx,&t,argv[1]) < 0 ||
        !std::isfinite(t) || ++f->samples > 8192 || interrupted(nullptr,f))
        return JS_ThrowRangeError(ctx,"Invalid sample or frame budget exhausted");
    auto env = f->env;
    jbyteArray arr = nullptr;
    if (argc == 7) {
        if (++f->images > 8) return JS_ThrowRangeError(ctx,"Image sample limit");
        double area[4];
        for (int i=0; i<4; ++i)
            if (JS_ToFloat64(ctx,area+i,argv[i+2]) < 0 || !std::isfinite(area[i]) || std::abs(area[i]) > 1000000)
                return JS_ThrowRangeError(ctx,"Invalid image sample");
        auto cls = env->GetObjectClass(f->reader);
        auto sample = env->GetMethodID(cls,"pixels","(IDDDDDZ)[B");
        env->DeleteLocalRef(cls);
        if (sample) arr = static_cast<jbyteArray>(env->CallObjectMethod(f->reader,sample,index,t,
            area[0],area[1],area[2],area[3],JS_ToBool(ctx,argv[6])));
    } else {
        arr = static_cast<jbyteArray>(env->CallObjectMethod(f->reader,f->read,index,t));
    }
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return JS_ThrowRangeError(ctx,"Cannot sample this track");
    }
    auto result = parse(ctx, env, arr);
    if (arr) env->DeleteLocalRef(arr);
    return result;
}

JSValue bootstrap(JSContext* ctx) {
    // Cache only bytecode compiled here, never bytes supplied by a document.
    thread_local std::vector<uint8_t> compiled;
    JSValue script;
    if (compiled.empty()) {
        script = JS_Eval(ctx,source,sizeof(source)-1,"<expression-host>",JS_EVAL_TYPE_GLOBAL | JS_EVAL_FLAG_COMPILE_ONLY);
        if (JS_IsException(script)) return script;
        size_t n = 0;
        auto data = JS_WriteObject(ctx,&n,script,JS_WRITE_OBJ_BYTECODE);
        if (data) { compiled.assign(data,data+n); js_free(ctx,data); }
    } else script = JS_ReadObject(ctx,compiled.data(),compiled.size(),JS_READ_OBJ_BYTECODE);
    if (JS_IsException(script)) return script;
    return JS_EvalFunction(ctx,script);
}
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_app_absentmotion_model_ExpressionNative_rewrite(JNIEnv* env,jobject,jbyteArray script) {
    auto n = env->GetArrayLength(script);
    if (n < 1 || n > 16384) return nullptr;
    std::vector<unsigned char> input(n), output(256 * 1024);
    env->GetByteArrayRegion(script,0,n,reinterpret_cast<jbyte*>(input.data()));
    auto size = am_rewrite(input.data(),n,output.data(),output.size());
    return size ? bytes(env,output.data(),size) : nullptr;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_app_absentmotion_model_ExpressionNative_render(JNIEnv* env,jobject,jobject reader,jbyteArray model,jbyteArray times) {
    auto method = env->GetMethodID(env->GetObjectClass(reader),"read","(ID)[B");
    if (!method) return nullptr;
    auto rt = JS_NewRuntime();
    if (!rt) return nullptr;
    JS_SetMemoryLimit(rt,32 * 1024 * 1024);
    JS_SetMaxStackSize(rt,256 * 1024);
    auto ctx = JS_NewContext(rt);
    if (!ctx) { JS_FreeRuntime(rt); return nullptr; }
    Frame frame{env,reader,method,Clock::now()+std::chrono::milliseconds(100)};
    JS_SetContextOpaque(ctx,&frame);
    JS_SetInterruptHandler(rt,interrupted,&frame);
    auto global = JS_GetGlobalObject(ctx);
    const char* names[] = {"__noise","__rnd","__wig"};
    for (int i=0; i<3; ++i)
        JS_SetPropertyStr(ctx,global,names[i],JS_NewCFunctionMagic(ctx,signalValue,names[i],8,JS_CFUNC_generic_magic,i));
    JS_SetPropertyStr(ctx,global,"__read",JS_NewCFunction(ctx,readValue,"__read",2));
    auto entry = bootstrap(ctx);
    JSValue args[] = {parse(ctx,env,model),parse(ctx,env,times)};
    auto result = JS_EXCEPTION;
    if (!JS_IsException(entry) && !JS_IsException(args[0]) && !JS_IsException(args[1]))
        result = JS_Call(ctx,entry,JS_UNDEFINED,2,args);
    jbyteArray out = nullptr;
    if (!JS_IsException(result) && JS_IsString(result)) {
        size_t len = 0;
        auto data = JS_ToCStringLen(ctx,&len,result);
        if (data) { out = bytes(env,data,len); JS_FreeCString(ctx,data); }
    }
    JS_FreeValue(ctx,result);
    JS_FreeValue(ctx,args[0]); JS_FreeValue(ctx,args[1]);
    JS_FreeValue(ctx,entry); JS_FreeValue(ctx,global);
    JS_FreeContext(ctx);
    JS_FreeRuntime(rt);
    return out;
}
