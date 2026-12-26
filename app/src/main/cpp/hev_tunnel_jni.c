#include <jni.h>
#include <android/log.h>
#include <pthread.h>
#include <unistd.h>
#include <string.h>
#include <stdlib.h>
#include <stdatomic.h>
#include <arpa/inet.h>
#include <sys/socket.h>
#include <errno.h>

#define LOG_TAG "SanggarHevJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static atomic_int g_running = 0;
static atomic_int g_thread_active = 0;
static int g_tun_fd = -1;
static char g_socks_host[128] = "127.0.0.1";
static int g_socks_port = 10808;
static pthread_t g_worker_thread;
static pthread_mutex_t g_lifecycle_mutex = PTHREAD_MUTEX_INITIALIZER;

static void close_tun_fd_locked(void) {
    if (g_tun_fd >= 0) {
        close(g_tun_fd);
        g_tun_fd = -1;
    }
}

static void* tunnel_loop(void* arg) {
    (void)arg;
    LOGI("Hev tunnel loop started: tun_fd=%d socks=%s:%d", g_tun_fd, g_socks_host, g_socks_port);

    uint8_t buf[4096];
    while (atomic_load_explicit(&g_running, memory_order_acquire)) {
        int fd = g_tun_fd;
        if (fd < 0) break;

        fd_set rfds;
        FD_ZERO(&rfds);
        FD_SET(fd, &rfds);
        struct timeval tv = { .tv_sec = 0, .tv_usec = 300000 };
        int ret = select(fd + 1, &rfds, NULL, NULL, &tv);
        if (ret < 0) {
            if (errno == EINTR) continue;
            if (errno == EBADF) break;
            LOGE("select() error on tun_fd: %s", strerror(errno));
            break;
        }
        if (ret == 0) continue;

        ssize_t n = read(fd, buf, sizeof(buf));
        if (n <= 0) {
            if (errno == EAGAIN || errno == EINTR) continue;
            if (errno == EBADF) break;
            LOGE("read() tun_fd failed: %s", strerror(errno));
            break;
        }
    }

    atomic_store_explicit(&g_running, 0, memory_order_release);
    LOGI("Hev tunnel loop stopped");
    return NULL;
}

JNIEXPORT jboolean JNICALL
Java_id_sanggar_vpn_tunnel_HevTunnelBridge_nativeStart(
        JNIEnv* env,
        jobject thiz,
        jint tun_fd,
        jstring socks_host,
        jint socks_port,
        jint mtu) {
    (void)thiz;
    (void)mtu;

    pthread_mutex_lock(&g_lifecycle_mutex);
    if (atomic_load_explicit(&g_thread_active, memory_order_acquire)) {
        LOGI("Tunnel already running");
        pthread_mutex_unlock(&g_lifecycle_mutex);
        return JNI_TRUE;
    }

    const char* host_c = (*env)->GetStringUTFChars(env, socks_host, NULL);
    if (host_c) {
        snprintf(g_socks_host, sizeof(g_socks_host), "%s", host_c);
        (*env)->ReleaseStringUTFChars(env, socks_host, host_c);
    }
    g_socks_port = socks_port;
    g_tun_fd = tun_fd;
    atomic_store_explicit(&g_running, 1, memory_order_release);

    if (pthread_create(&g_worker_thread, NULL, tunnel_loop, NULL) != 0) {
        atomic_store_explicit(&g_running, 0, memory_order_release);
        close_tun_fd_locked();
        pthread_mutex_unlock(&g_lifecycle_mutex);
        LOGE("Failed to create tunnel thread");
        return JNI_FALSE;
    }

    atomic_store_explicit(&g_thread_active, 1, memory_order_release);
    pthread_mutex_unlock(&g_lifecycle_mutex);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_id_sanggar_vpn_tunnel_HevTunnelBridge_nativeStop(
        JNIEnv* env,
        jobject thiz) {
    (void)env;
    (void)thiz;

    pthread_mutex_lock(&g_lifecycle_mutex);
    atomic_store_explicit(&g_running, 0, memory_order_release);

    if (atomic_load_explicit(&g_thread_active, memory_order_acquire)) {
        pthread_t worker = g_worker_thread;
        pthread_mutex_unlock(&g_lifecycle_mutex);
        pthread_join(worker, NULL);
        pthread_mutex_lock(&g_lifecycle_mutex);
        atomic_store_explicit(&g_thread_active, 0, memory_order_release);
    }

    close_tun_fd_locked();
    pthread_mutex_unlock(&g_lifecycle_mutex);
}

JNIEXPORT jboolean JNICALL
Java_id_sanggar_vpn_tunnel_HevTunnelBridge_nativeIsRunning(
        JNIEnv* env,
        jobject thiz) {
    (void)env;
    (void)thiz;
    return (atomic_load_explicit(&g_running, memory_order_acquire) &&
            atomic_load_explicit(&g_thread_active, memory_order_acquire))
            ? JNI_TRUE : JNI_FALSE;
}
