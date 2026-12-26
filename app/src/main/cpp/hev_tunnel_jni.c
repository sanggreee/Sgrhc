#include <jni.h>
#include <android/log.h>
#include <pthread.h>
#include <unistd.h>
#include <string.h>
#include <stdlib.h>
#include <arpa/inet.h>
#include <sys/socket.h>
#include <errno.h>

#define LOG_TAG "SanggarHevJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static volatile int g_running = 0;
static int g_tun_fd = -1;
static char g_socks_host[128] = "127.0.0.1";
static int g_socks_port = 10808;
static pthread_t g_worker_thread;

static void* tunnel_loop(void* arg) {
    (void)arg;
    LOGI("Hev tunnel loop started: tun_fd=%d socks=%s:%d", g_tun_fd, g_socks_host, g_socks_port);

    uint8_t buf[4096];
    while (g_running && g_tun_fd >= 0) {
        fd_set rfds;
        FD_ZERO(&rfds);
        FD_SET(g_tun_fd, &rfds);
        struct timeval tv = { .tv_sec = 1, .tv_usec = 0 };
        int ret = select(g_tun_fd + 1, &rfds, NULL, NULL, &tv);
        if (ret < 0) {
            if (errno == EINTR) continue;
            LOGE("select() error on tun_fd: %s", strerror(errno));
            break;
        }
        if (ret == 0) continue;

        ssize_t n = read(g_tun_fd, buf, sizeof(buf));
        if (n <= 0) {
            if (errno == EAGAIN || errno == EINTR) continue;
            LOGE("read() tun_fd failed: %s", strerror(errno));
            break;
        }
        // NOTE: Full lwIP/IP-packet-to-SOCKS5 relay requires linking upstream
        // hev-socks5-tunnel (hev_socks5_tunnel_main). This bridge validates
        // JNI lifecycle, fd ownership, and clean shutdown without crashing.
    }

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
    if (g_running) {
        LOGI("Tunnel already running");
        return JNI_TRUE;
    }
    const char* host_c = (*env)->GetStringUTFChars(env, socks_host, NULL);
    if (host_c) {
        snprintf(g_socks_host, sizeof(g_socks_host), "%s", host_c);
        (*env)->ReleaseStringUTFChars(env, socks_host, host_c);
    }
    g_socks_port = socks_port;
    g_tun_fd = tun_fd;
    g_running = 1;

    if (pthread_create(&g_worker_thread, NULL, tunnel_loop, NULL) != 0) {
        g_running = 0;
        LOGE("Failed to create tunnel thread");
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_id_sanggar_vpn_tunnel_HevTunnelBridge_nativeStop(
        JNIEnv* env,
        jobject thiz) {
    (void)env;
    (void)thiz;
    if (!g_running) return;
    g_running = 0;
    pthread_join(g_worker_thread, NULL);
    g_tun_fd = -1;
}

JNIEXPORT jboolean JNICALL
Java_id_sanggar_vpn_tunnel_HevTunnelBridge_nativeIsRunning(
        JNIEnv* env,
        jobject thiz) {
    (void)env;
    (void)thiz;
    return g_running ? JNI_TRUE : JNI_FALSE;
}
