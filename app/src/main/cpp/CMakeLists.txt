cmake_minimum_required(VERSION 3.22.1)
project(voxstrokeheap CXX)

add_library(voxstrokeheap SHARED heappurge.cpp)

target_compile_options(voxstrokeheap PRIVATE -Wall -Werror)
