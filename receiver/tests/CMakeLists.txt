find_package(GTest REQUIRED)
find_package(nlohmann_json 3.10 REQUIRED)
find_package(Qt6 6.4 REQUIRED COMPONENTS Test)
include(GoogleTest)

# Ortak protokol test vektörleri (depo kökü/protocol/vectors).
set(YANSIT_VECTORS_DIR "${PROJECT_SOURCE_DIR}/../protocol/vectors" CACHE PATH "protocol/vectors dizini")
if(NOT EXISTS "${YANSIT_VECTORS_DIR}/vectors.json")
    message(FATAL_ERROR "vectors.json bulunamadı: ${YANSIT_VECTORS_DIR}")
endif()

add_executable(yansit_tests
    test_address_selection.cpp
    test_closing.cpp
    test_frame_parser.cpp
    test_identity.cpp
    test_ink.cpp
    test_latency_pattern.cpp
    test_mdns.cpp
    test_media.cpp
    test_pairing.cpp
    test_platform.cpp
    test_session.cpp
    test_update_checker.cpp
    test_vectors.cpp
    test_video_fit.cpp
)
target_compile_definitions(yansit_tests PRIVATE YANSIT_VECTORS_DIR="${YANSIT_VECTORS_DIR}")
target_link_libraries(yansit_tests PRIVATE yansit_core nlohmann_json::nlohmann_json GTest::gtest GTest::gtest_main)
# GLib allocates per-thread data in a constructor; gst_init in test_media makes LeakSanitizer see it.
gtest_discover_tests(yansit_tests DISCOVERY_TIMEOUT 60
    PROPERTIES ENVIRONMENT "LSAN_OPTIONS=suppressions=${CMAKE_CURRENT_SOURCE_DIR}/lsan.supp")

# Fingers and drawing of the board pen; without a GPU, so with the software scene graph.
add_executable(yansit_ink_tests
    test_ink_canvas.cpp
    ${PROJECT_SOURCE_DIR}/src/media/InkCanvas.cpp
    ${PROJECT_SOURCE_DIR}/src/media/InkCanvas.h)
target_link_libraries(yansit_ink_tests PRIVATE yansit_core Qt6::Gui Qt6::Quick Qt6::Test GTest::gtest)
add_test(NAME ink_canvas COMMAND yansit_ink_tests)
set_tests_properties(ink_canvas PROPERTIES
    ENVIRONMENT "QT_QPA_PLATFORM=offscreen;QT_FATAL_WARNINGS=1;QT_QUICK_BACKEND=software;XDG_RUNTIME_DIR=${CMAKE_CURRENT_BINARY_DIR}/xdg-runtime;LSAN_OPTIONS=suppressions=${CMAKE_CURRENT_SOURCE_DIR}/lsan.supp;ASAN_OPTIONS=fast_unwind_on_malloc=0"
    TIMEOUT 30)

file(MAKE_DIRECTORY ${CMAKE_CURRENT_BINARY_DIR}/xdg-runtime)
file(CHMOD ${CMAKE_CURRENT_BINARY_DIR}/xdg-runtime DIRECTORY_PERMISSIONS OWNER_READ OWNER_WRITE OWNER_EXECUTE)

# Uygulama duman testi: QML yüklenmeli, hiçbir Qt uyarısı olmamalı (QT_FATAL_WARNINGS).
# ASan: x86_64 Debian kütüphaneleri çerçeve işaretçisiz derlenir; sızıntı yığınlarının tam çıkması (ve
# lsan.supp'taki işlev adlarının eşleşmesi) için yavaş (DWARF) geri sarma kullanılır.
add_test(NAME app_smoke COMMAND casthop --windowed --exit-after 1500 --port 47899)
set_tests_properties(app_smoke PROPERTIES
    ENVIRONMENT "QT_QPA_PLATFORM=offscreen;QT_FATAL_WARNINGS=1;QT_QUICK_BACKEND=software;XDG_RUNTIME_DIR=${CMAKE_CURRENT_BINARY_DIR}/xdg-runtime;XDG_DATA_HOME=${CMAKE_CURRENT_BINARY_DIR}/xdg-data;LSAN_OPTIONS=suppressions=${CMAKE_CURRENT_SOURCE_DIR}/lsan.supp;ASAN_OPTIONS=fast_unwind_on_malloc=0"
    TIMEOUT 30)
