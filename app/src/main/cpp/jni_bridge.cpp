#include <jni.h>
#include <android/log.h>
#include <string>
#include <vector>
#include <thread>
#include <atomic>
#include <unistd.h>
#include <fcntl.h>
#include <cstdio>
#include <cstring>
#include <sys/stat.h>
#include <errno.h>
#include <pthread.h>

#include "nii_dicom_batch.h"
#include "print.h"

#define LOG_TAG "dcm2niix_jni"
#define ALOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define ALOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

struct CallbackCtx {
    JavaVM* vm = nullptr;
    jobject cbGlobal = nullptr;
    jmethodID onLog = nullptr;
    std::atomic<int> pipeRead{-1};
    std::atomic<bool> running{false};
};

static void emitLog(CallbackCtx* ctx, const char* msg) {
    if (!ctx || !ctx->cbGlobal || !ctx->onLog || !msg || !*msg) return;
    JNIEnv* env = nullptr;
    bool attached = false;
    if (ctx->vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        if (ctx->vm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
        attached = true;
    }
    jstring jmsg = env->NewStringUTF(msg);
    if (jmsg) {
        env->CallVoidMethod(ctx->cbGlobal, ctx->onLog, jmsg);
        env->DeleteLocalRef(jmsg);
    }
    if (env->ExceptionCheck()) env->ExceptionClear();
    if (attached) ctx->vm->DetachCurrentThread();
}

static void pumpPipe(CallbackCtx* ctx) {
    int fd = ctx->pipeRead.load();
    std::string pending;
    char buf[1024];
    while (ctx->running.load()) {
        ssize_t n = read(fd, buf, sizeof(buf) - 1);
        if (n > 0) {
            buf[n] = 0;
            pending.append(buf, n);
            size_t pos;
            while ((pos = pending.find('\n')) != std::string::npos) {
                std::string line = pending.substr(0, pos);
                if (!line.empty() && line.back() == '\r') line.pop_back();
                if (!line.empty()) emitLog(ctx, line.c_str());
                pending.erase(0, pos + 1);
            }
        } else if (n == 0) {
            break;
        } else {
            if (errno == EINTR) continue;
            break;
        }
    }
    if (!pending.empty()) emitLog(ctx, pending.c_str());
}

struct ConvertArgs {
    const char* inDir;
    const char* outDir;
    const double* series;
    int nSeries;
    bool listOnly;
    CallbackCtx* ctx;
    int status;
};

static void* runConvert(void* raw) {
    auto* args = static_cast<ConvertArgs*>(raw);
    struct TDCMopts opts;
    setDefaultOpts(&opts, nullptr);
    opts.isGz = 1;
    opts.isCreateBIDS = 1;
    opts.isVerbose = 1;
    opts.isProgress = 0;
    if (args->listOnly) {
        opts.numSeries = kSeriesListJSON;
    } else if (args->series && args->nSeries > 0) {
        opts.numSeries = args->nSeries < MAX_NUM_SERIES ? args->nSeries : MAX_NUM_SERIES;
        for (int i = 0; i < opts.numSeries; i++) opts.seriesNumber[i] = args->series[i];
    }
    strncpy(opts.indir, args->inDir, sizeof(opts.indir) - 1);
    opts.indir[sizeof(opts.indir) - 1] = 0;
    strncpy(opts.outdir, args->outDir, sizeof(opts.outdir) - 1);
    opts.outdir[sizeof(opts.outdir) - 1] = 0;
    strncpy(opts.filename, "%s_%p", sizeof(opts.filename) - 1);
    opts.filename[sizeof(opts.filename) - 1] = 0;
    mkdir(args->outDir, 0775);

    ALOGI("dcm2niix in=%s out=%s list=%d nSeries=%d", args->inDir, args->outDir, args->listOnly ? 1 : 0, args->nSeries);
    emitLog(args->ctx, args->listOnly ? "Scanning DICOM series..." : "Starting dcm2niix conversion...");

    try {
        args->status = nii_loadDir(&opts);
    } catch (...) {
        ALOGE("nii_loadDir threw exception");
        emitLog(args->ctx, "dcm2niix threw an exception");
        args->status = -999;
    }

    char done[128];
    snprintf(done, sizeof(done), "dcm2niix finished with status %d", args->status);
    emitLog(args->ctx, done);
    return nullptr;
}

static int runWithBigStack(const char* inDir, const char* outDir, const double* series, int nSeries, bool listOnly, CallbackCtx* ctx) {
    ConvertArgs args{inDir, outDir, series, nSeries, listOnly, ctx, 0};
    pthread_t worker;
    pthread_attr_t attr;
    pthread_attr_init(&attr);
    pthread_attr_setstacksize(&attr, 16 * 1024 * 1024);
    int rc = pthread_create(&worker, &attr, runConvert, &args);
    pthread_attr_destroy(&attr);
    if (rc == 0) {
        pthread_join(worker, nullptr);
    } else {
        ALOGE("pthread_create failed: %d", rc);
        emitLog(ctx, "Failed to start conversion thread");
        args.status = -200;
    }
    return args.status;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_mricrogl_android_Dcm2NiixBridge_convertDirectory(
        JNIEnv* env, jobject /*thiz*/, jstring jInDir, jstring jOutDir, jobject jCallback) {

    const char* inDir = env->GetStringUTFChars(jInDir, nullptr);
    const char* outDir = env->GetStringUTFChars(jOutDir, nullptr);
    if (!inDir || !outDir) {
        if (inDir) env->ReleaseStringUTFChars(jInDir, inDir);
        if (outDir) env->ReleaseStringUTFChars(jOutDir, outDir);
        return -100;
    }

    CallbackCtx ctx;
    env->GetJavaVM(&ctx.vm);
    ctx.cbGlobal = jCallback ? env->NewGlobalRef(jCallback) : nullptr;
    if (ctx.cbGlobal) {
        jclass cbCls = env->GetObjectClass(ctx.cbGlobal);
        ctx.onLog = env->GetMethodID(cbCls, "onLog", "(Ljava/lang/String;)V");
        env->DeleteLocalRef(cbCls);
        if (env->ExceptionCheck()) { env->ExceptionClear(); ctx.onLog = nullptr; }
    }

    int pipeFds[2] = {-1, -1};
    int savedStdout = -1, savedStderr = -1;
    std::thread pump;
    if (pipe(pipeFds) == 0) {
        savedStdout = dup(STDOUT_FILENO);
        savedStderr = dup(STDERR_FILENO);
        dup2(pipeFds[1], STDOUT_FILENO);
        dup2(pipeFds[1], STDERR_FILENO);
        close(pipeFds[1]);
        pipeFds[1] = -1;
        ctx.pipeRead.store(pipeFds[0]);
        ctx.running.store(true);
        pump = std::thread(pumpPipe, &ctx);
    }

    int status = runWithBigStack(inDir, outDir, nullptr, 0, false, &ctx);

    fflush(stdout);
    fflush(stderr);
    if (savedStdout != -1) { dup2(savedStdout, STDOUT_FILENO); close(savedStdout); }
    if (savedStderr != -1) { dup2(savedStderr, STDERR_FILENO); close(savedStderr); }
    ctx.running.store(false);
    if (pipeFds[0] != -1) { close(pipeFds[0]); pipeFds[0] = -1; }
    if (pump.joinable()) pump.join();

    if (ctx.cbGlobal) env->DeleteGlobalRef(ctx.cbGlobal);
    env->ReleaseStringUTFChars(jInDir, inDir);
    env->ReleaseStringUTFChars(jOutDir, outDir);
    return status;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_mricrogl_android_Dcm2NiixBridge_listSeries(
        JNIEnv* env, jobject /*thiz*/, jstring jInDir, jstring jOutDir, jobject jCallback) {

    const char* inDir = env->GetStringUTFChars(jInDir, nullptr);
    const char* outDir = env->GetStringUTFChars(jOutDir, nullptr);
    if (!inDir || !outDir) {
        if (inDir) env->ReleaseStringUTFChars(jInDir, inDir);
        if (outDir) env->ReleaseStringUTFChars(jOutDir, outDir);
        return env->NewStringUTF("[]");
    }

    CallbackCtx ctx;
    env->GetJavaVM(&ctx.vm);
    ctx.cbGlobal = jCallback ? env->NewGlobalRef(jCallback) : nullptr;
    if (ctx.cbGlobal) {
        jclass cbCls = env->GetObjectClass(ctx.cbGlobal);
        ctx.onLog = env->GetMethodID(cbCls, "onLog", "(Ljava/lang/String;)V");
        env->DeleteLocalRef(cbCls);
        if (env->ExceptionCheck()) { env->ExceptionClear(); ctx.onLog = nullptr; }
    }

    int pipeFds[2] = {-1, -1};
    int savedStdout = -1, savedStderr = -1;
    std::thread pump;
    if (pipe(pipeFds) == 0) {
        savedStdout = dup(STDOUT_FILENO);
        savedStderr = dup(STDERR_FILENO);
        dup2(pipeFds[1], STDOUT_FILENO);
        dup2(pipeFds[1], STDERR_FILENO);
        close(pipeFds[1]);
        pipeFds[1] = -1;
        ctx.pipeRead.store(pipeFds[0]);
        ctx.running.store(true);
        pump = std::thread(pumpPipe, &ctx);
    }

    runWithBigStack(inDir, outDir, nullptr, 0, true, &ctx);

    fflush(stdout);
    fflush(stderr);
    if (savedStdout != -1) { dup2(savedStdout, STDOUT_FILENO); close(savedStdout); }
    if (savedStderr != -1) { dup2(savedStderr, STDERR_FILENO); close(savedStderr); }
    ctx.running.store(false);
    if (pipeFds[0] != -1) { close(pipeFds[0]); pipeFds[0] = -1; }
    if (pump.joinable()) pump.join();

    std::string json = "[]";
    std::string path = std::string(outDir) + "/dcm2niix_series.json";
    FILE* f = fopen(path.c_str(), "rb");
    if (f) {
        fseek(f, 0, SEEK_END);
        long sz = ftell(f);
        fseek(f, 0, SEEK_SET);
        if (sz > 0 && sz < 5 * 1024 * 1024) {
            json.resize((size_t)sz);
            fread(&json[0], 1, (size_t)sz, f);
        }
        fclose(f);
    }

    if (ctx.cbGlobal) env->DeleteGlobalRef(ctx.cbGlobal);
    env->ReleaseStringUTFChars(jInDir, inDir);
    env->ReleaseStringUTFChars(jOutDir, outDir);
    return env->NewStringUTF(json.c_str());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_mricrogl_android_Dcm2NiixBridge_convertSeries(
        JNIEnv* env, jobject /*thiz*/, jstring jInDir, jstring jOutDir, jdoubleArray jSeries, jobject jCallback) {

    const char* inDir = env->GetStringUTFChars(jInDir, nullptr);
    const char* outDir = env->GetStringUTFChars(jOutDir, nullptr);
    if (!inDir || !outDir) {
        if (inDir) env->ReleaseStringUTFChars(jInDir, inDir);
        if (outDir) env->ReleaseStringUTFChars(jOutDir, outDir);
        return -100;
    }

    std::vector<double> series;
    if (jSeries) {
        jsize n = env->GetArrayLength(jSeries);
        series.resize(n);
        env->GetDoubleArrayRegion(jSeries, 0, n, series.data());
    }

    CallbackCtx ctx;
    env->GetJavaVM(&ctx.vm);
    ctx.cbGlobal = jCallback ? env->NewGlobalRef(jCallback) : nullptr;
    if (ctx.cbGlobal) {
        jclass cbCls = env->GetObjectClass(ctx.cbGlobal);
        ctx.onLog = env->GetMethodID(cbCls, "onLog", "(Ljava/lang/String;)V");
        env->DeleteLocalRef(cbCls);
        if (env->ExceptionCheck()) { env->ExceptionClear(); ctx.onLog = nullptr; }
    }

    int pipeFds[2] = {-1, -1};
    int savedStdout = -1, savedStderr = -1;
    std::thread pump;
    if (pipe(pipeFds) == 0) {
        savedStdout = dup(STDOUT_FILENO);
        savedStderr = dup(STDERR_FILENO);
        dup2(pipeFds[1], STDOUT_FILENO);
        dup2(pipeFds[1], STDERR_FILENO);
        close(pipeFds[1]);
        pipeFds[1] = -1;
        ctx.pipeRead.store(pipeFds[0]);
        ctx.running.store(true);
        pump = std::thread(pumpPipe, &ctx);
    }

    int status = runWithBigStack(inDir, outDir, series.empty() ? nullptr : series.data(), (int)series.size(), false, &ctx);

    fflush(stdout);
    fflush(stderr);
    if (savedStdout != -1) { dup2(savedStdout, STDOUT_FILENO); close(savedStdout); }
    if (savedStderr != -1) { dup2(savedStderr, STDERR_FILENO); close(savedStderr); }
    ctx.running.store(false);
    if (pipeFds[0] != -1) { close(pipeFds[0]); pipeFds[0] = -1; }
    if (pump.joinable()) pump.join();

    if (ctx.cbGlobal) env->DeleteGlobalRef(ctx.cbGlobal);
    env->ReleaseStringUTFChars(jInDir, inDir);
    env->ReleaseStringUTFChars(jOutDir, outDir);
    return status;
}
