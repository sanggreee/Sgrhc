cmake_minimum_required(VERSION 3.22.1)
project("sanggar_hev_tunnel")

set(HEV_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/hev-socks5-tunnel")

add_library(hev-socks5-tunnel SHARED
    hev_tunnel_jni.c
)

target_include_directories(hev-socks5-tunnel PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${HEV_DIR}/src
)

find_library(log-lib log)
target_link_libraries(hev-socks5-tunnel ${log-lib})
