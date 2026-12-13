cmake_minimum_required(VERSION 3.22.1)
project(winehost C)
add_library(winehost SHARED winehost.c compositor.c sc_compositor.c)
target_link_libraries(winehost log android EGL GLESv2)
