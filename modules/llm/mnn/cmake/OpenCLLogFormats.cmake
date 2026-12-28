# MNN 3.6.1 的映射文件长度是 size_t，缓冲区字节数表达式则是浮点数。
# 只替换当前构建的编译副本，避免并行 ABI 写入共享的 FetchContent 源码。
function(operit_fix_opencl_log_formats)
    get_target_property(opencl_dir MNN_CL SOURCE_DIR)
    get_target_property(sources MNN_CL SOURCES)
    set(original "${opencl_dir}/core/OpenCLBackend.cpp")
    list(FIND sources "${original}" index)
    if(index EQUAL -1)
        message(FATAL_ERROR "MNN_CL 不再使用预期的 OpenCLBackend.cpp，请复核日志格式补丁。")
    endif()

    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${original}")
    file(READ "${original}" source)
    string(REPLACE "Invalid file size %d, now need file size %d"
                   "Invalid file size %zu, now need file size %zu" source "${source}")
    # 四位量化时 typeSize 为 0.5，不能提前取整；可变参数会将乘积提升为 double。
    string(REPLACE [=[size=%zu\n", size*typeSize)]=] [=[size=%.0f\n", size*typeSize)]=] source "${source}")

    set(patched "${CMAKE_CURRENT_BINARY_DIR}/operit_opencl/OpenCLBackend.cpp")
    file(CONFIGURE OUTPUT "${patched}" CONTENT "${source}" @ONLY)
    # 副本离开了原始目录，需在 MNN_CL 所在作用域为它恢复相对头文件的搜索路径。
    set_property(SOURCE "${patched}" TARGET_DIRECTORY MNN_CL
                 APPEND PROPERTY INCLUDE_DIRECTORIES "${opencl_dir}/core")
    list(REMOVE_AT sources ${index})
    list(INSERT sources ${index} "${patched}")
    set_property(TARGET MNN_CL PROPERTY SOURCES "${sources}")
endfunction()
