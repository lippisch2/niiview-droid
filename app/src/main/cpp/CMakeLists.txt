cmake_minimum_required(VERSION 3.22.1)
project(mricrogl_native LANGUAGES C CXX)

set(CMAKE_C_STANDARD 99)
set(CMAKE_CXX_STANDARD 14)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

add_definitions(-D_CRT_SECURE_NO_DEPRECATE)
add_definitions(-DmyDisableMiniZ)
add_definitions(-DmyEnableJNIFTI)
add_definitions(-DmyEnableJPEGLS)
add_definitions(-DUSE_OPENJPEG)
add_definitions(-DOPJ_STATIC)

# ---- OpenJPEG (JPEG2000) ----
set(OPJ_SRCS
    openjpeg/src/lib/openjp2/thread.c
    openjpeg/src/lib/openjp2/bio.c
    openjpeg/src/lib/openjp2/cio.c
    openjpeg/src/lib/openjp2/dwt.c
    openjpeg/src/lib/openjp2/event.c
    openjpeg/src/lib/openjp2/ht_dec.c
    openjpeg/src/lib/openjp2/image.c
    openjpeg/src/lib/openjp2/invert.c
    openjpeg/src/lib/openjp2/j2k.c
    openjpeg/src/lib/openjp2/jp2.c
    openjpeg/src/lib/openjp2/mct.c
    openjpeg/src/lib/openjp2/mqc.c
    openjpeg/src/lib/openjp2/openjpeg.c
    openjpeg/src/lib/openjp2/opj_clock.c
    openjpeg/src/lib/openjp2/pi.c
    openjpeg/src/lib/openjp2/t1.c
    openjpeg/src/lib/openjp2/t1_ht_generate_luts.c
    openjpeg/src/lib/openjp2/t2.c
    openjpeg/src/lib/openjp2/tcd.c
    openjpeg/src/lib/openjp2/tgt.c
    openjpeg/src/lib/openjp2/function_list.c
    openjpeg/src/lib/openjp2/opj_malloc.c
    openjpeg/src/lib/openjp2/sparse_array.c
)
add_library(openjp2 STATIC ${OPJ_SRCS})
target_include_directories(openjp2 PUBLIC
    ${CMAKE_CURRENT_SOURCE_DIR}/openjpeg/src/lib/openjp2
    ${CMAKE_CURRENT_BINARY_DIR}/openjpeg
)
# Generate opj_config.h / opj_config_private.h expected by OpenJPEG
file(MAKE_DIRECTORY ${CMAKE_CURRENT_BINARY_DIR}/openjpeg)
file(WRITE ${CMAKE_CURRENT_BINARY_DIR}/openjpeg/opj_config.h
"#define OPJ_HAVE_STDINT_H 1\n#define OPJ_VERSION_MAJOR 2\n#define OPJ_VERSION_MINOR 5\n#define OPJ_VERSION_BUILD 4\n#define OPJ_PACKAGE_VERSION \"2.5.4\"\n")
file(WRITE ${CMAKE_CURRENT_BINARY_DIR}/openjpeg/opj_config_private.h
"#define OPJ_HAVE_INTTYPES_H 1\n#define OPJ_HAVE_STDINT_H 1\n#define OPJ_HAVE_MALLOC_H 1\n#define OPJ_HAVE_MEMALIGN 0\n#define OPJ_HAVE_POSIX_MEMALIGN 1\n#define OPJ_HAVE__ALIGNED_MALLOC 0\n#define OPJ_BIG_ENDIAN 0\n#define MUTEX_pthread 1\n")
target_compile_definitions(openjp2 PRIVATE OPJ_STATIC)

# ---- dcm2niix ----
set(DCM2NIIX_DIR ${CMAKE_CURRENT_SOURCE_DIR}/dcm2niix/console)
file(GLOB CHARLS_SRCS ${DCM2NIIX_DIR}/charls/*.cpp)
set(DCM2NIIX_SRCS
    ${DCM2NIIX_DIR}/nii_dicom.cpp
    ${DCM2NIIX_DIR}/jpg_0XC3.cpp
    ${DCM2NIIX_DIR}/dicom_fragments.cpp
    ${DCM2NIIX_DIR}/ujpeg.cpp
    ${DCM2NIIX_DIR}/nifti1_io_core.cpp
    ${DCM2NIIX_DIR}/nii_foreign.cpp
    ${DCM2NIIX_DIR}/nii_ortho.cpp
    ${DCM2NIIX_DIR}/nii_dicom_batch.cpp
    ${DCM2NIIX_DIR}/reproin.cpp
    ${DCM2NIIX_DIR}/cJSON.cpp
    ${DCM2NIIX_DIR}/base64.cpp
    ${CHARLS_SRCS}
)

add_library(dcm2niix_jni SHARED
    jni_bridge.cpp
    ${DCM2NIIX_SRCS}
)

target_include_directories(dcm2niix_jni PRIVATE
    ${DCM2NIIX_DIR}
    ${DCM2NIIX_DIR}/charls
    ${CMAKE_CURRENT_SOURCE_DIR}/openjpeg/src/lib/openjp2
    ${CMAKE_CURRENT_BINARY_DIR}/openjpeg
)

target_compile_definitions(dcm2niix_jni PRIVATE
    myDisableMiniZ
    myEnableJNIFTI
    myEnableJPEGLS
    USE_OPENJPEG
    OPJ_STATIC
)

target_compile_options(dcm2niix_jni PRIVATE -Wall -Wno-unused-parameter -Wno-sign-compare -Wno-format -Wno-deprecated-declarations)

find_library(log-lib log)
find_library(z-lib z)
target_link_libraries(dcm2niix_jni openjp2 ${log-lib} ${z-lib})
