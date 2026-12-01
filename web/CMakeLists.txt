# Browser build (Emscripten) of the HP1/HP2 engine: SDL3 + the (patched) SurrealEngine + Emscripten's OpenAL, WebGL2 through the
# engine's OpenGL ES 3.0 render device. Stage 4 of docs/superpowers/plans: this is the first-frame (G1) spike.
#   web/build.sh        configures and builds into build-web/
cmake_minimum_required(VERSION 3.22)
project(flipendo_web LANGUAGES C CXX)

# The engine declares SurrealVideo SHARED; under Emscripten that becomes a separate side module (.so) the page would have to serve
# and load at run time. One module is simpler: with no shared-library support CMake builds it static.
set_property(GLOBAL PROPERTY TARGET_SUPPORTS_SHARED_LIBS FALSE)

set(ENGINE ${CMAKE_CURRENT_LIST_DIR}/../src/engine)
# The game runs on the page's main thread: SDL's SwapWindow yields to the browser each frame (JSPI), so the blocking game loop never
# freezes the page and the canvas is an ordinary one: no threads, no cross-origin isolation headers. Exceptions are wasm exceptions.
add_compile_options(-fwasm-exceptions)
add_link_options(-fwasm-exceptions)
# The engine has only ever run with 64-bit pointers (on wasm32 script strings come out empty): wasm64 is the default, Chrome 133+ and
# Firefox 134+ (no Safari yet); -DWEB_MEMORY64=OFF builds the wasm32 that does not work yet.
option(WEB_MEMORY64 "Build wasm64" ON)
if(WEB_MEMORY64)
	add_compile_options(-sMEMORY64=1)
	add_link_options(-sMEMORY64=1)
endif()
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -include ${CMAKE_CURRENT_LIST_DIR}/compat.h")
set(ENABLE_SDL2 OFF CACHE BOOL "" FORCE)
set(SDL_SHARED OFF CACHE BOOL "" FORCE)
set(SDL_STATIC ON CACHE BOOL "" FORCE)
set(SDL_TEST_LIBRARY OFF CACHE BOOL "" FORCE)
set(SDL_TESTS OFF CACHE BOOL "" FORCE)
add_subdirectory(${CMAKE_CURRENT_LIST_DIR}/../android/deps/SDL SDL3 EXCLUDE_FROM_ALL)
add_subdirectory(${ENGINE} engine EXCLUDE_FROM_ALL)

# (compat.h is force-included into every C++ file, see the flags above)

option(WEB_PROFILE "Keep function names in the wasm (web/tools/cdp-run.mjs --profile shows where the time goes)" OFF)
option(WEB_DEBUG_INPUT "Log mouse events in the window code" OFF)
if(WEB_DEBUG_INPUT)
	target_compile_definitions(surrealwidgets PRIVATE WEB_DEBUG_INPUT)
	target_compile_definitions(SurrealCommon PRIVATE WEB_DEBUG_INPUT)
endif()
option(WEB_DEBUG_GL "Check glGetError after every GL call and print the failing function" OFF)
add_executable(flipendo web_main.cpp gl_stubs.cpp touch_state.cpp)
if(WEB_PROFILE)
	target_link_options(flipendo PRIVATE --profiling-funcs)
endif()
if(WEB_DEBUG_GL)
	target_link_options(flipendo PRIVATE -sGL_ASSERTIONS=1 -sASSERTIONS=1)
endif()
target_include_directories(flipendo PRIVATE ${ENGINE}/SurrealEngine ${ENGINE}/SurrealWidgets/include ${ENGINE}/Thirdparty)
set_target_properties(flipendo PROPERTIES CXX_STANDARD 20 SUFFIX ".js")
target_link_options(flipendo PRIVATE
	-sJSPI
	-sALLOW_MEMORY_GROWTH=1 -sINITIAL_MEMORY=512MB -sMAXIMUM_MEMORY=4GB -sSTACK_SIZE=5MB
	-sMAX_WEBGL_VERSION=2 -sFULL_ES3=1 -sFORCE_FILESYSTEM=1 -sEXIT_RUNTIME=1
	-sEXPORTED_RUNTIME_METHODS=FS,ccall -sENVIRONMENT=web)
target_link_libraries(flipendo PRIVATE SurrealCommon SDL3::SDL3 surrealwidgets surrealgpu openmpt SurrealVideo openal)
