#include <jni.h>
#include <android/log.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#define VK_USE_PLATFORM_ANDROID_KHR
#include <vulkan/vulkan.h>
#include "runtime/script_host.hpp"
#include "runtime/script_runtime_package.h"
#include "runtime/scripting.hpp"
#include "runtime_shaders.hpp"

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstddef>
#include <mutex>
#include <sstream>
#include <string>
#include <thread>
#include <vector>
#include <cmath>
#include <cstring>

namespace {

constexpr jint kAbiVersion = RUNTIME_ANDROID_ABI;
static_assert(runtime::kScriptAbiVersion == RUNTIME_SCRIPT_ABI_VERSION);
static_assert(RUNTIME_SCRIPT_PACKAGE_ABI_VERSION == 1u,
              "Script runtime package ABI must remain pinned until a negotiated migration exists");
static_assert(sizeof(runtime::ScriptObjectHandle) == sizeof(std::uint32_t) * 2,
              "Script handles must remain two fixed-width words at the native boundary");
std::mutex g_mutex;
ANativeWindow* g_window = nullptr;
VkInstance g_instance = VK_NULL_HANDLE;
VkSurfaceKHR g_surface = VK_NULL_HANDLE;
VkPhysicalDevice g_physicalDevice = VK_NULL_HANDLE;
VkDevice g_device = VK_NULL_HANDLE;
VkQueue g_graphicsQueue = VK_NULL_HANDLE;
uint32_t g_graphicsQueueFamily = UINT32_MAX;
VkSwapchainKHR g_swapchain = VK_NULL_HANDLE;
VkCommandPool g_commandPool = VK_NULL_HANDLE;
VkCommandBuffer g_commandBuffer = VK_NULL_HANDLE;
VkFence g_submitFence = VK_NULL_HANDLE;
VkSemaphore g_imageAvailableSemaphore = VK_NULL_HANDLE;
VkSemaphore g_renderFinishedSemaphore = VK_NULL_HANDLE;
std::vector<VkImage> g_swapchainImages;
std::vector<VkImageView> g_swapchainImageViews;
std::vector<VkImage> g_depthImages;
std::vector<VkDeviceMemory> g_depthMemories;
std::vector<VkImageView> g_depthImageViews;
std::vector<VkFramebuffer> g_framebuffers;
VkFormat g_swapchainFormat = VK_FORMAT_UNDEFINED;
VkFormat g_depthFormat = VK_FORMAT_UNDEFINED;
VkExtent2D g_swapchainExtent{};
VkRenderPass g_renderPass = VK_NULL_HANDLE;
VkPipelineLayout g_pipelineLayout = VK_NULL_HANDLE;
VkPipeline g_graphicsPipeline = VK_NULL_HANDLE;
VkBuffer g_vertexBuffer = VK_NULL_HANDLE;
VkDeviceMemory g_vertexMemory = VK_NULL_HANDLE;
std::thread g_renderThread;
std::atomic<bool> g_renderRunning{ false };
std::atomic<int> g_debugNextFrameResult{ VK_SUCCESS };
std::string g_rendererStopReason;
bool g_resizeRequested = false;
bool g_fenceSubmitted = false;
uint64_t g_frameCounter = 0;
uint64_t g_metricWindowFrames = 0;
double g_metricWindowFrameTimeMs = 0.0;
float g_measuredFps = 0.0f;
float g_averageFrameTimeMs = 0.0f;
std::chrono::steady_clock::time_point g_metricWindowStart = std::chrono::steady_clock::now();
std::string g_gpuName;
uint32_t g_gpuApiVersion = VK_API_VERSION_1_0;
uint32_t g_width = 0;
uint32_t g_height = 0;

struct RuntimeObject {
    int primitive = -1;
    bool visible = false;
    float x = 0.0f, y = 0.0f, z = 0.0f;
    float rotationX = 0.0f, rotationY = 0.0f, rotationZ = 0.0f;
    float scaleX = 1.0f, scaleY = 1.0f, scaleZ = 1.0f;
};

struct RuntimeCamera {
    float x = 0.0f, y = 1.5f, z = 6.0f;
    float rotationX = 0.0f, rotationY = 0.0f, rotationZ = 0.0f;
    float fov = 1.04719755f, nearPlane = 0.1f, farPlane = 1000.0f;
    bool editorViewBasis = false;
    float editorTargetX = 0.0f, editorTargetY = 0.0f, editorTargetZ = 0.0f;
    float editorDistance = 10.0f;
};

struct Vertex {
    float position[3];
    float color[3];
    float normal[3];
};

struct MeshRange { uint32_t firstVertex; uint32_t vertexCount; };
std::vector<RuntimeObject> g_sceneObjects;
RuntimeCamera g_camera;
MeshRange g_cubeRange{}, g_sphereRange{}, g_planeRange{};
// The landscape editor can expose more than twenty grid intervals across the
// viewport at close zoom. Keep enough lines on both sides of the camera target
// so the reference grid does not disappear at the screen edges.
constexpr uint32_t kEditorGridLinesPerAxis = 65;
constexpr uint32_t kEditorGroundArrowVertices = 2 * 3;
constexpr uint32_t kEditorYAxisVertices = 2 * 6 + 4 * 3;
constexpr uint32_t kMaxEditorGridVertices =
    kEditorGridLinesPerAxis * 2 * 6 + kEditorGroundArrowVertices + kEditorYAxisVertices;
uint32_t g_editorGridVertexOffset = 0;
std::vector<Vertex> g_editorGridVertices;

struct Vec3 { float x, y, z; };
struct Mat4 { float v[16]{}; };

jint packVersion(uint32_t v) {
    return static_cast<jint>((VK_API_VERSION_MAJOR(v) << 16) |
                             (VK_API_VERSION_MINOR(v) << 8) |
                             VK_API_VERSION_PATCH(v));
}

jstring toJavaString(JNIEnv* env, const std::string& value) {
    return env->NewStringUTF(value.c_str());
}

Vec3 add(Vec3 a, Vec3 b) { return { a.x + b.x, a.y + b.y, a.z + b.z }; }
Vec3 sub(Vec3 a, Vec3 b) { return { a.x - b.x, a.y - b.y, a.z - b.z }; }
Vec3 mul(Vec3 a, float s) { return { a.x * s, a.y * s, a.z * s }; }
float dot(Vec3 a, Vec3 b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
Vec3 cross(Vec3 a, Vec3 b) {
    return { a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x };
}
Vec3 normalized(Vec3 value) {
    const float length = std::sqrt(std::max(dot(value, value), 1.0e-12f));
    return mul(value, 1.0f / length);
}

Mat4 identityMatrix() {
    Mat4 result{};
    result.v[0] = result.v[5] = result.v[10] = result.v[15] = 1.0f;
    return result;
}

Mat4 multiply(const Mat4& a, const Mat4& b) {
    Mat4 result{};
    for (uint32_t column = 0; column < 4; ++column) {
        for (uint32_t row = 0; row < 4; ++row) {
            for (uint32_t k = 0; k < 4; ++k) {
                result.v[column * 4 + row] += a.v[k * 4 + row] * b.v[column * 4 + k];
            }
        }
    }
    return result;
}

Mat4 translationMatrix(float x, float y, float z) {
    Mat4 result = identityMatrix();
    result.v[12] = x;
    result.v[13] = y;
    result.v[14] = z;
    return result;
}

Mat4 scaleMatrix(float x, float y, float z) {
    Mat4 result{};
    result.v[0] = x;
    result.v[5] = y;
    result.v[10] = z;
    result.v[15] = 1.0f;
    return result;
}

Mat4 rotationXMatrix(float angle) {
    Mat4 result = identityMatrix();
    const float c = std::cos(angle), s = std::sin(angle);
    result.v[5] = c; result.v[9] = -s;
    result.v[6] = s; result.v[10] = c;
    return result;
}

Mat4 rotationYMatrix(float angle) {
    Mat4 result = identityMatrix();
    const float c = std::cos(angle), s = std::sin(angle);
    result.v[0] = c; result.v[8] = s;
    result.v[2] = -s; result.v[10] = c;
    return result;
}

Mat4 rotationZMatrix(float angle) {
    Mat4 result = identityMatrix();
    const float c = std::cos(angle), s = std::sin(angle);
    result.v[0] = c; result.v[4] = -s;
    result.v[1] = s; result.v[5] = c;
    return result;
}

Mat4 modelMatrix(const RuntimeObject& object) {
    Mat4 result = translationMatrix(object.x, object.y, object.z);
    result = multiply(result, rotationZMatrix(object.rotationZ));
    result = multiply(result, rotationYMatrix(object.rotationY));
    result = multiply(result, rotationXMatrix(object.rotationX));
    return multiply(result, scaleMatrix(object.scaleX, object.scaleY, object.scaleZ));
}

Vec3 rotateEuler(Vec3 value, float x, float y, float z) {
    const float cx = std::cos(x), sx = std::sin(x);
    const float cy = std::cos(y), sy = std::sin(y);
    const float cz = std::cos(z), sz = std::sin(z);
    Vec3 rx{ value.x, value.y * cx - value.z * sx, value.y * sx + value.z * cx };
    Vec3 ry{ rx.x * cy + rx.z * sy, rx.y, -rx.x * sy + rx.z * cy };
    return { ry.x * cz - ry.y * sz, ry.x * sz + ry.y * cz, ry.z };
}

Mat4 viewProjectionMatrix(const RuntimeCamera& camera, float aspect) {
    const Vec3 eye{ camera.x, camera.y, camera.z };
    const Vec3 forward = normalized(rotateEuler({ 0.0f, 0.0f, -1.0f },
                                                camera.rotationX, camera.rotationY, camera.rotationZ));
    const Vec3 worldUp{ 0.0f, 1.0f, 0.0f };
    Vec3 right = camera.editorViewBasis
        ? normalized(cross(worldUp, forward))
        : normalized(cross(forward, worldUp));
    if (dot(right, right) < 0.5f) right = { 1.0f, 0.0f, 0.0f };
    const Vec3 up = camera.editorViewBasis
        ? normalized(cross(forward, right))
        : normalized(cross(right, forward));

    Mat4 view{};
    view.v[0] = right.x; view.v[4] = right.y; view.v[8] = right.z; view.v[12] = -dot(right, eye);
    view.v[1] = up.x; view.v[5] = up.y; view.v[9] = up.z; view.v[13] = -dot(up, eye);
    view.v[2] = -forward.x; view.v[6] = -forward.y; view.v[10] = -forward.z;
    view.v[14] = dot(forward, eye);
    view.v[15] = 1.0f;

    const float nearPlane = std::max(camera.nearPlane, 0.01f);
    const float farPlane = std::max(camera.farPlane, nearPlane + 1.0f);
    const float fov = std::clamp(camera.fov, 0.1f, 2.8f);
    const float f = 1.0f / std::tan(fov * 0.5f);
    Mat4 projection{};
    projection.v[0] = f / std::max(aspect, 0.1f);
    projection.v[5] = -f;
    projection.v[10] = farPlane / (nearPlane - farPlane);
    projection.v[11] = -1.0f;
    projection.v[14] = (farPlane * nearPlane) / (nearPlane - farPlane);
    return multiply(projection, view);
}

void appendVertex(std::vector<Vertex>& vertices, Vec3 position, Vec3 color, Vec3 normal) {
    vertices.push_back({ { position.x, position.y, position.z },
                         { color.x, color.y, color.z },
                         { normal.x, normal.y, normal.z } });
}

void appendQuad(std::vector<Vertex>& vertices, const Vec3 corners[4], Vec3 normal, Vec3 color) {
    const uint32_t indices[] = { 0, 1, 2, 0, 2, 3 };
    for (uint32_t index : indices) appendVertex(vertices, corners[index], color, normal);
}

void buildSceneGeometry(std::vector<Vertex>& vertices) {
    const Vec3 white{ 0.82f, 0.86f, 0.90f };
    const Vec3 faces[][4] = {
        { { -0.5f,-0.5f, 0.5f }, { 0.5f,-0.5f, 0.5f }, { 0.5f,0.5f,0.5f }, { -0.5f,0.5f,0.5f } },
        { { 0.5f,-0.5f,-0.5f }, { -0.5f,-0.5f,-0.5f }, { -0.5f,0.5f,-0.5f }, { 0.5f,0.5f,-0.5f } },
        { { 0.5f,-0.5f,0.5f }, { 0.5f,-0.5f,-0.5f }, { 0.5f,0.5f,-0.5f }, { 0.5f,0.5f,0.5f } },
        { { -0.5f,-0.5f,-0.5f }, { -0.5f,-0.5f,0.5f }, { -0.5f,0.5f,0.5f }, { -0.5f,0.5f,-0.5f } },
        { { -0.5f,0.5f,0.5f }, { 0.5f,0.5f,0.5f }, { 0.5f,0.5f,-0.5f }, { -0.5f,0.5f,-0.5f } },
        { { -0.5f,-0.5f,-0.5f }, { 0.5f,-0.5f,-0.5f }, { 0.5f,-0.5f,0.5f }, { -0.5f,-0.5f,0.5f } },
    };
    const Vec3 normals[] = { {0,0,1}, {0,0,-1}, {1,0,0}, {-1,0,0}, {0,1,0}, {0,-1,0} };
    for (uint32_t face = 0; face < 6; ++face) appendQuad(vertices, faces[face], normals[face], white);
    g_cubeRange = { 0, static_cast<uint32_t>(vertices.size()) };

    g_sphereRange.firstVertex = static_cast<uint32_t>(vertices.size());
    constexpr uint32_t slices = 20, stacks = 12;
    for (uint32_t stack = 0; stack < stacks; ++stack) {
        const float phi0 = -1.570796327f + 3.141592654f * static_cast<float>(stack) / stacks;
        const float phi1 = -1.570796327f + 3.141592654f * static_cast<float>(stack + 1) / stacks;
        for (uint32_t slice = 0; slice < slices; ++slice) {
            const float theta0 = 6.283185307f * static_cast<float>(slice) / slices;
            const float theta1 = 6.283185307f * static_cast<float>(slice + 1) / slices;
            const Vec3 points[] = {
                { 0.5f * std::cos(phi0) * std::cos(theta0), 0.5f * std::sin(phi0), 0.5f * std::cos(phi0) * std::sin(theta0) },
                { 0.5f * std::cos(phi0) * std::cos(theta1), 0.5f * std::sin(phi0), 0.5f * std::cos(phi0) * std::sin(theta1) },
                { 0.5f * std::cos(phi1) * std::cos(theta1), 0.5f * std::sin(phi1), 0.5f * std::cos(phi1) * std::sin(theta1) },
                { 0.5f * std::cos(phi1) * std::cos(theta0), 0.5f * std::sin(phi1), 0.5f * std::cos(phi1) * std::sin(theta0) },
            };
            const uint32_t indices[] = { 0, 1, 2, 0, 2, 3 };
            for (uint32_t index : indices) {
                const Vec3 point = points[index];
                appendVertex(vertices, point, { 0.72f, 0.82f, 0.88f }, normalized(point));
            }
        }
    }
    g_sphereRange.vertexCount = static_cast<uint32_t>(vertices.size()) - g_sphereRange.firstVertex;

    g_planeRange.firstVertex = static_cast<uint32_t>(vertices.size());
    const Vec3 plane[] = { { -5,0,-5 }, { -5,0,5 }, { 5,0,5 }, { 5,0,-5 } };
    appendQuad(vertices, plane, { 0,1,0 }, { 0.48f, 0.56f, 0.52f });
    g_planeRange.vertexCount = static_cast<uint32_t>(vertices.size()) - g_planeRange.firstVertex;
}

float niceGridStep(float desired) {
    const float safeDesired = std::clamp(desired, 0.0001f, 10000.0f);
    float decade = 1.0f;
    while (decade * 10.0f <= safeDesired) decade *= 10.0f;
    while (decade > safeDesired) decade *= 0.1f;
    const float normalizedStep = safeDesired / decade;
    if (normalizedStep < 1.5f) return decade;
    if (normalizedStep < 3.5f) return decade * 2.0f;
    if (normalizedStep < 7.5f) return decade * 5.0f;
    return decade * 10.0f;
}

void buildEditorGridGeometry(std::vector<Vertex>& vertices, const RuntimeCamera& camera,
                             uint32_t viewportHeight) {
    vertices.clear();
    if (!camera.editorViewBasis || viewportHeight == 0) return;

    const float height = static_cast<float>(viewportHeight);
    const float worldPerPixel = 2.0f * std::max(camera.editorDistance, 0.01f) *
        std::tan(std::clamp(camera.fov, 0.1f, 2.8f) * 0.5f) / height;
    const float gridStep = niceGridStep(worldPerPixel * 42.0f);
    const float halfWidth = std::clamp(worldPerPixel * 0.7f, 0.00001f, gridStep * 0.04f);
    const float centerX = std::clamp(std::round(camera.editorTargetX / gridStep), -1000000.0f, 1000000.0f);
    const float centerZ = std::clamp(std::round(camera.editorTargetZ / gridStep), -1000000.0f, 1000000.0f);
    const float groundY = 0.002f;
    const float axisY = groundY + 0.002f;
    const Vec3 minorColor{ 0.20f, 0.24f, 0.27f };
    const Vec3 majorColor{ 0.31f, 0.37f, 0.40f };
    const Vec3 xAxisColor{ 0.95f, 0.20f, 0.20f };
    const Vec3 yAxisColor{ 0.20f, 0.92f, 0.30f };
    const Vec3 zAxisColor{ 0.20f, 0.48f, 1.00f };
    const Vec3 up{ 0.0f, 1.0f, 0.0f };

    vertices.reserve(kMaxEditorGridVertices);
    const int halfLineCount = static_cast<int>(kEditorGridLinesPerAxis / 2);
    const float gridExtent = static_cast<float>(halfLineCount) * gridStep;
    for (int offset = -halfLineCount; offset <= halfLineCount; ++offset) {
        const float xIndex = centerX + static_cast<float>(offset);
        const float x = xIndex * gridStep;
        const bool isZAxis = xIndex == 0.0f;
        const Vec3 xColor = isZAxis ? zAxisColor
            : (static_cast<int>(std::abs(xIndex)) % 5 == 0 ? majorColor : minorColor);
        const float xLineY = groundY + (isZAxis ? axisY - groundY : 0.0f);
        const Vec3 xLine[] = {
            { x - halfWidth, xLineY, camera.editorTargetZ - gridExtent },
            { x + halfWidth, xLineY, camera.editorTargetZ - gridExtent },
            { x + halfWidth, xLineY, camera.editorTargetZ + gridExtent },
            { x - halfWidth, xLineY, camera.editorTargetZ + gridExtent },
        };
        appendQuad(vertices, xLine, up, xColor);

        const float zIndex = centerZ + static_cast<float>(offset);
        const float z = zIndex * gridStep;
        const bool isXAxis = zIndex == 0.0f;
        const Vec3 zColor = isXAxis ? xAxisColor
            : (static_cast<int>(std::abs(zIndex)) % 5 == 0 ? majorColor : minorColor);
        const float zLineY = groundY + (isXAxis ? axisY - groundY : 0.0f);
        const Vec3 zLine[] = {
            { camera.editorTargetX - gridExtent, zLineY, z - halfWidth },
            { camera.editorTargetX + gridExtent, zLineY, z - halfWidth },
            { camera.editorTargetX + gridExtent, zLineY, z + halfWidth },
            { camera.editorTargetX - gridExtent, zLineY, z + halfWidth },
        };
        appendQuad(vertices, zLine, up, zColor);
    }

    // Short positive-direction markers stay near the world origin instead of
    // disappearing at the far edge of the camera-centered grid.
    const float arrowLength = gridStep * 0.35f;
    const float arrowHalfWidth = gridStep * 0.14f;
    const float axisLength = std::max(gridStep * 2.0f, 0.02f);
    const Vec3 xTip{ axisLength, axisY + 0.002f, 0.0f };
    const Vec3 xBaseLeft{ axisLength - arrowLength, axisY + 0.002f, -arrowHalfWidth };
    const Vec3 xBaseRight{ axisLength - arrowLength, axisY + 0.002f, arrowHalfWidth };
    appendVertex(vertices, xTip, xAxisColor, up);
    appendVertex(vertices, xBaseLeft, xAxisColor, up);
    appendVertex(vertices, xBaseRight, xAxisColor, up);

    const Vec3 zTip{ 0.0f, axisY + 0.002f, axisLength };
    const Vec3 zBaseRight{ arrowHalfWidth, axisY + 0.002f, axisLength - arrowLength };
    const Vec3 zBaseLeft{ -arrowHalfWidth, axisY + 0.002f, axisLength - arrowLength };
    appendVertex(vertices, zTip, zAxisColor, up);
    appendVertex(vertices, zBaseRight, zAxisColor, up);
    appendVertex(vertices, zBaseLeft, zAxisColor, up);

    const float yAxisTop = axisLength;
    const float yArrowLength = std::max(gridStep * 0.35f, 0.0001f);
    const float yArrowHalfWidth = std::max(gridStep * 0.14f, 0.00005f);
    const float yShaftBottom = axisY + 0.002f;
    const float yShaftTop = yAxisTop - yArrowLength;
    const float yShaftHalfWidth = std::max(gridStep * 0.012f, 0.00001f);
    const Vec3 yShaftXY[] = {
        { -yShaftHalfWidth, yShaftBottom, 0.0f },
        { yShaftHalfWidth, yShaftBottom, 0.0f },
        { yShaftHalfWidth, yShaftTop, 0.0f },
        { -yShaftHalfWidth, yShaftTop, 0.0f },
    };
    appendQuad(vertices, yShaftXY, { 0.0f, 0.0f, 1.0f }, yAxisColor);
    const Vec3 yShaftYZ[] = {
        { 0.0f, yShaftBottom, -yShaftHalfWidth },
        { 0.0f, yShaftTop, -yShaftHalfWidth },
        { 0.0f, yShaftTop, yShaftHalfWidth },
        { 0.0f, yShaftBottom, yShaftHalfWidth },
    };
    appendQuad(vertices, yShaftYZ, { 1.0f, 0.0f, 0.0f }, yAxisColor);

    const Vec3 yTip{ 0.0f, yAxisTop, 0.0f };
    const float yBase = yAxisTop - yArrowLength;
    const Vec3 yCorners[] = {
        { -yArrowHalfWidth, yBase, -yArrowHalfWidth },
        { yArrowHalfWidth, yBase, -yArrowHalfWidth },
        { yArrowHalfWidth, yBase, yArrowHalfWidth },
        { -yArrowHalfWidth, yBase, yArrowHalfWidth },
    };
    const Vec3 yArrowCenter{ 0.0f, yBase + yArrowLength * 0.25f, 0.0f };
    for (uint32_t corner = 0; corner < 4; ++corner) {
        const Vec3 a = yCorners[corner];
        const Vec3 b = yCorners[(corner + 1) % 4];
        const Vec3 ab{ a.x - yTip.x, a.y - yTip.y, a.z - yTip.z };
        const Vec3 ac{ b.x - yTip.x, b.y - yTip.y, b.z - yTip.z };
        Vec3 normal = normalized(cross(ab, ac));
        const Vec3 faceCenter{ (yTip.x + a.x + b.x) / 3.0f,
                               (yTip.y + a.y + b.y) / 3.0f,
                               (yTip.z + a.z + b.z) / 3.0f };
        const Vec3 outward{ faceCenter.x - yArrowCenter.x,
                            faceCenter.y - yArrowCenter.y,
                            faceCenter.z - yArrowCenter.z };
        if (dot(normal, outward) < 0.0f) normal = { -normal.x, -normal.y, -normal.z };
        appendVertex(vertices, yTip, yAxisColor, normal);
        appendVertex(vertices, a, yAxisColor, normal);
        appendVertex(vertices, b, yAxisColor, normal);
    }
}

uint32_t findMemoryType(uint32_t typeBits, VkMemoryPropertyFlags properties) {
    VkPhysicalDeviceMemoryProperties memoryProperties{};
    vkGetPhysicalDeviceMemoryProperties(g_physicalDevice, &memoryProperties);
    for (uint32_t index = 0; index < memoryProperties.memoryTypeCount; ++index) {
        if ((typeBits & (1u << index)) != 0 &&
            (memoryProperties.memoryTypes[index].propertyFlags & properties) == properties) return index;
    }
    return UINT32_MAX;
}

bool createBuffer(VkDeviceSize size, VkBufferUsageFlags usage, VkMemoryPropertyFlags properties,
                  VkBuffer* buffer, VkDeviceMemory* memory, std::string* error) {
    VkBufferCreateInfo bufferInfo{ VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO };
    bufferInfo.size = size;
    bufferInfo.usage = usage;
    bufferInfo.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    VkResult result = vkCreateBuffer(g_device, &bufferInfo, nullptr, buffer);
    if (result != VK_SUCCESS) {
        *error = "vkCreateBuffer=" + std::to_string(result);
        return false;
    }
    VkMemoryRequirements requirements{};
    vkGetBufferMemoryRequirements(g_device, *buffer, &requirements);
    const uint32_t memoryType = findMemoryType(requirements.memoryTypeBits, properties);
    if (memoryType == UINT32_MAX) {
        *error = "no compatible Vulkan buffer memory type";
        return false;
    }
    VkMemoryAllocateInfo allocation{ VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO };
    allocation.allocationSize = requirements.size;
    allocation.memoryTypeIndex = memoryType;
    result = vkAllocateMemory(g_device, &allocation, nullptr, memory);
    if (result != VK_SUCCESS) {
        *error = "vkAllocateMemory(buffer)=" + std::to_string(result);
        return false;
    }
    result = vkBindBufferMemory(g_device, *buffer, *memory, 0);
    if (result != VK_SUCCESS) {
        *error = "vkBindBufferMemory=" + std::to_string(result);
        return false;
    }
    return true;
}

bool createGraphicsResourcesLocked(std::string* error) {
    std::vector<Vertex> vertices;
    buildSceneGeometry(vertices);
    g_editorGridVertexOffset = static_cast<uint32_t>(vertices.size());
    g_editorGridVertices.clear();
    g_editorGridVertices.reserve(kMaxEditorGridVertices);
    const VkDeviceSize vertexBufferSize =
        (vertices.size() + kMaxEditorGridVertices) * sizeof(Vertex);
    if (!createBuffer(vertexBufferSize, VK_BUFFER_USAGE_VERTEX_BUFFER_BIT,
                      VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT,
                      &g_vertexBuffer, &g_vertexMemory, error)) return false;
    void* mapped = nullptr;
    VkResult result = vkMapMemory(g_device, g_vertexMemory, 0, vertices.size() * sizeof(Vertex), 0, &mapped);
    if (result != VK_SUCCESS) {
        *error = "vkMapMemory(vertex buffer)=" + std::to_string(result);
        return false;
    }
    std::memcpy(mapped, vertices.data(), vertices.size() * sizeof(Vertex));
    vkUnmapMemory(g_device, g_vertexMemory);

    g_swapchainImageViews.resize(g_swapchainImages.size(), VK_NULL_HANDLE);
    for (size_t i = 0; i < g_swapchainImages.size(); ++i) {
        VkImageViewCreateInfo viewInfo{ VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO };
        viewInfo.image = g_swapchainImages[i];
        viewInfo.viewType = VK_IMAGE_VIEW_TYPE_2D;
        viewInfo.format = g_swapchainFormat;
        viewInfo.components = { VK_COMPONENT_SWIZZLE_IDENTITY, VK_COMPONENT_SWIZZLE_IDENTITY,
                                VK_COMPONENT_SWIZZLE_IDENTITY, VK_COMPONENT_SWIZZLE_IDENTITY };
        viewInfo.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
        viewInfo.subresourceRange.levelCount = 1;
        viewInfo.subresourceRange.layerCount = 1;
        result = vkCreateImageView(g_device, &viewInfo, nullptr, &g_swapchainImageViews[i]);
        if (result != VK_SUCCESS) {
            *error = "vkCreateImageView(swapchain)=" + std::to_string(result);
            return false;
        }
    }

    const VkFormat depthCandidates[] = {
        VK_FORMAT_D32_SFLOAT, VK_FORMAT_D24_UNORM_S8_UINT, VK_FORMAT_D16_UNORM,
    };
    for (VkFormat candidate : depthCandidates) {
        VkFormatProperties properties{};
        vkGetPhysicalDeviceFormatProperties(g_physicalDevice, candidate, &properties);
        if ((properties.optimalTilingFeatures & VK_FORMAT_FEATURE_DEPTH_STENCIL_ATTACHMENT_BIT) != 0) {
            g_depthFormat = candidate;
            break;
        }
    }
    if (g_depthFormat == VK_FORMAT_UNDEFINED) {
        *error = "no depth attachment format is supported";
        return false;
    }

    VkAttachmentDescription attachments[2]{};
    attachments[0].format = g_swapchainFormat;
    attachments[0].samples = VK_SAMPLE_COUNT_1_BIT;
    attachments[0].loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
    attachments[0].storeOp = VK_ATTACHMENT_STORE_OP_STORE;
    attachments[0].stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
    attachments[0].stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
    attachments[0].initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    attachments[0].finalLayout = VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
    attachments[1].format = g_depthFormat;
    attachments[1].samples = VK_SAMPLE_COUNT_1_BIT;
    attachments[1].loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
    attachments[1].storeOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
    attachments[1].stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
    attachments[1].stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
    attachments[1].initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    attachments[1].finalLayout = VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL;
    VkAttachmentReference colorReference{ 0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL };
    VkAttachmentReference depthReference{ 1, VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL };
    VkSubpassDescription subpass{};
    subpass.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
    subpass.colorAttachmentCount = 1;
    subpass.pColorAttachments = &colorReference;
    subpass.pDepthStencilAttachment = &depthReference;
    VkSubpassDependency dependency{};
    dependency.srcSubpass = VK_SUBPASS_EXTERNAL;
    dependency.dstSubpass = 0;
    dependency.srcStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT |
                              VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT;
    dependency.dstStageMask = dependency.srcStageMask;
    dependency.dstAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT |
                               VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT;
    VkRenderPassCreateInfo renderPassInfo{ VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO };
    renderPassInfo.attachmentCount = 2;
    renderPassInfo.pAttachments = attachments;
    renderPassInfo.subpassCount = 1;
    renderPassInfo.pSubpasses = &subpass;
    renderPassInfo.dependencyCount = 1;
    renderPassInfo.pDependencies = &dependency;
    result = vkCreateRenderPass(g_device, &renderPassInfo, nullptr, &g_renderPass);
    if (result != VK_SUCCESS) {
        *error = "vkCreateRenderPass=" + std::to_string(result);
        return false;
    }

    g_depthImages.resize(g_swapchainImages.size(), VK_NULL_HANDLE);
    g_depthMemories.resize(g_swapchainImages.size(), VK_NULL_HANDLE);
    g_depthImageViews.resize(g_swapchainImages.size(), VK_NULL_HANDLE);
    g_framebuffers.resize(g_swapchainImages.size(), VK_NULL_HANDLE);
    for (size_t i = 0; i < g_swapchainImages.size(); ++i) {
        VkImageCreateInfo imageInfo{ VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO };
        imageInfo.imageType = VK_IMAGE_TYPE_2D;
        imageInfo.format = g_depthFormat;
        imageInfo.extent = { g_swapchainExtent.width, g_swapchainExtent.height, 1 };
        imageInfo.mipLevels = 1;
        imageInfo.arrayLayers = 1;
        imageInfo.samples = VK_SAMPLE_COUNT_1_BIT;
        imageInfo.tiling = VK_IMAGE_TILING_OPTIMAL;
        imageInfo.usage = VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT;
        imageInfo.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        imageInfo.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        result = vkCreateImage(g_device, &imageInfo, nullptr, &g_depthImages[i]);
        if (result != VK_SUCCESS) {
            *error = "vkCreateImage(depth)=" + std::to_string(result);
            return false;
        }
        VkMemoryRequirements requirements{};
        vkGetImageMemoryRequirements(g_device, g_depthImages[i], &requirements);
        const uint32_t memoryType = findMemoryType(requirements.memoryTypeBits,
                                                   VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        if (memoryType == UINT32_MAX) {
            *error = "no device-local memory for depth image";
            return false;
        }
        VkMemoryAllocateInfo allocation{ VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO };
        allocation.allocationSize = requirements.size;
        allocation.memoryTypeIndex = memoryType;
        result = vkAllocateMemory(g_device, &allocation, nullptr, &g_depthMemories[i]);
        if (result != VK_SUCCESS) {
            *error = "vkAllocateMemory(depth)=" + std::to_string(result);
            return false;
        }
        result = vkBindImageMemory(g_device, g_depthImages[i], g_depthMemories[i], 0);
        if (result != VK_SUCCESS) {
            *error = "vkBindImageMemory(depth)=" + std::to_string(result);
            return false;
        }
        VkImageViewCreateInfo depthViewInfo{ VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO };
        depthViewInfo.image = g_depthImages[i];
        depthViewInfo.viewType = VK_IMAGE_VIEW_TYPE_2D;
        depthViewInfo.format = g_depthFormat;
        depthViewInfo.subresourceRange.aspectMask = VK_IMAGE_ASPECT_DEPTH_BIT;
        depthViewInfo.subresourceRange.levelCount = 1;
        depthViewInfo.subresourceRange.layerCount = 1;
        result = vkCreateImageView(g_device, &depthViewInfo, nullptr, &g_depthImageViews[i]);
        if (result != VK_SUCCESS) {
            *error = "vkCreateImageView(depth)=" + std::to_string(result);
            return false;
        }
        const VkImageView framebufferAttachments[] = { g_swapchainImageViews[i], g_depthImageViews[i] };
        VkFramebufferCreateInfo framebufferInfo{ VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO };
        framebufferInfo.renderPass = g_renderPass;
        framebufferInfo.attachmentCount = 2;
        framebufferInfo.pAttachments = framebufferAttachments;
        framebufferInfo.width = g_swapchainExtent.width;
        framebufferInfo.height = g_swapchainExtent.height;
        framebufferInfo.layers = 1;
        result = vkCreateFramebuffer(g_device, &framebufferInfo, nullptr, &g_framebuffers[i]);
        if (result != VK_SUCCESS) {
            *error = "vkCreateFramebuffer=" + std::to_string(result);
            return false;
        }
    }

    const VkPushConstantRange pushConstants{ VK_SHADER_STAGE_VERTEX_BIT, 0, 112 };
    VkPipelineLayoutCreateInfo layoutInfo{ VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO };
    layoutInfo.pushConstantRangeCount = 1;
    layoutInfo.pPushConstantRanges = &pushConstants;
    result = vkCreatePipelineLayout(g_device, &layoutInfo, nullptr, &g_pipelineLayout);
    if (result != VK_SUCCESS) {
        *error = "vkCreatePipelineLayout=" + std::to_string(result);
        return false;
    }
    VkShaderModuleCreateInfo vertexModuleInfo{ VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO };
    vertexModuleInfo.codeSize = sizeof(runtime_android_shaders::kSceneVertSpirv);
    vertexModuleInfo.pCode = runtime_android_shaders::kSceneVertSpirv;
    VkShaderModule vertexModule = VK_NULL_HANDLE;
    result = vkCreateShaderModule(g_device, &vertexModuleInfo, nullptr, &vertexModule);
    if (result != VK_SUCCESS) {
        *error = "vkCreateShaderModule(vertex)=" + std::to_string(result);
        return false;
    }
    VkShaderModuleCreateInfo fragmentModuleInfo{ VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO };
    fragmentModuleInfo.codeSize = sizeof(runtime_android_shaders::kSceneFragSpirv);
    fragmentModuleInfo.pCode = runtime_android_shaders::kSceneFragSpirv;
    VkShaderModule fragmentModule = VK_NULL_HANDLE;
    result = vkCreateShaderModule(g_device, &fragmentModuleInfo, nullptr, &fragmentModule);
    if (result != VK_SUCCESS) {
        vkDestroyShaderModule(g_device, vertexModule, nullptr);
        *error = "vkCreateShaderModule(fragment)=" + std::to_string(result);
        return false;
    }
    VkPipelineShaderStageCreateInfo stages[2]{};
    stages[0] = { VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO };
    stages[0].stage = VK_SHADER_STAGE_VERTEX_BIT;
    stages[0].module = vertexModule;
    stages[0].pName = "main";
    stages[1] = { VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO };
    stages[1].stage = VK_SHADER_STAGE_FRAGMENT_BIT;
    stages[1].module = fragmentModule;
    stages[1].pName = "main";
    VkVertexInputBindingDescription binding{ 0, sizeof(Vertex), VK_VERTEX_INPUT_RATE_VERTEX };
    VkVertexInputAttributeDescription attributes[] = {
        { 0, 0, VK_FORMAT_R32G32B32_SFLOAT, offsetof(Vertex, position) },
        { 1, 0, VK_FORMAT_R32G32B32_SFLOAT, offsetof(Vertex, color) },
        { 2, 0, VK_FORMAT_R32G32B32_SFLOAT, offsetof(Vertex, normal) },
    };
    VkPipelineVertexInputStateCreateInfo vertexInput{ VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO };
    vertexInput.vertexBindingDescriptionCount = 1;
    vertexInput.pVertexBindingDescriptions = &binding;
    vertexInput.vertexAttributeDescriptionCount = 3;
    vertexInput.pVertexAttributeDescriptions = attributes;
    VkPipelineInputAssemblyStateCreateInfo assembly{ VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO };
    assembly.topology = VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST;
    VkPipelineViewportStateCreateInfo viewport{ VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO };
    viewport.viewportCount = 1;
    viewport.scissorCount = 1;
    VkPipelineRasterizationStateCreateInfo rasterization{ VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO };
    rasterization.polygonMode = VK_POLYGON_MODE_FILL;
    rasterization.cullMode = VK_CULL_MODE_NONE;
    rasterization.frontFace = VK_FRONT_FACE_COUNTER_CLOCKWISE;
    rasterization.lineWidth = 1.0f;
    VkPipelineMultisampleStateCreateInfo multisampling{ VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO };
    multisampling.rasterizationSamples = VK_SAMPLE_COUNT_1_BIT;
    VkPipelineDepthStencilStateCreateInfo depthState{ VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO };
    depthState.depthTestEnable = VK_TRUE;
    depthState.depthWriteEnable = VK_TRUE;
    depthState.depthCompareOp = VK_COMPARE_OP_LESS;
    VkPipelineColorBlendAttachmentState blendAttachment{};
    blendAttachment.colorWriteMask = VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT |
                                     VK_COLOR_COMPONENT_B_BIT | VK_COLOR_COMPONENT_A_BIT;
    VkPipelineColorBlendStateCreateInfo blend{ VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO };
    blend.attachmentCount = 1;
    blend.pAttachments = &blendAttachment;
    const VkDynamicState dynamicStates[] = { VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR };
    VkPipelineDynamicStateCreateInfo dynamic{ VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO };
    dynamic.dynamicStateCount = 2;
    dynamic.pDynamicStates = dynamicStates;
    VkGraphicsPipelineCreateInfo pipelineInfo{ VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO };
    pipelineInfo.stageCount = 2;
    pipelineInfo.pStages = stages;
    pipelineInfo.pVertexInputState = &vertexInput;
    pipelineInfo.pInputAssemblyState = &assembly;
    pipelineInfo.pViewportState = &viewport;
    pipelineInfo.pRasterizationState = &rasterization;
    pipelineInfo.pMultisampleState = &multisampling;
    pipelineInfo.pDepthStencilState = &depthState;
    pipelineInfo.pColorBlendState = &blend;
    pipelineInfo.pDynamicState = &dynamic;
    pipelineInfo.layout = g_pipelineLayout;
    pipelineInfo.renderPass = g_renderPass;
    pipelineInfo.subpass = 0;
    result = vkCreateGraphicsPipelines(g_device, VK_NULL_HANDLE, 1, &pipelineInfo, nullptr, &g_graphicsPipeline);
    vkDestroyShaderModule(g_device, fragmentModule, nullptr);
    vkDestroyShaderModule(g_device, vertexModule, nullptr);
    if (result != VK_SUCCESS) {
        *error = "vkCreateGraphicsPipelines=" + std::to_string(result);
        return false;
    }
    return true;
}

VkResult drawSceneFrameLocked(std::string* error) {
    const auto frameStart = std::chrono::steady_clock::now();
    if (g_swapchain == VK_NULL_HANDLE || g_commandBuffer == VK_NULL_HANDLE ||
        g_submitFence == VK_NULL_HANDLE || g_swapchainImages.empty() ||
        g_graphicsPipeline == VK_NULL_HANDLE) {
        *error = "render resources are not initialized";
        return VK_ERROR_INITIALIZATION_FAILED;
    }

    buildEditorGridGeometry(g_editorGridVertices, g_camera, g_swapchainExtent.height);
    if (!g_editorGridVertices.empty() && g_editorGridVertices.size() <= kMaxEditorGridVertices) {
        // Rendering is serialized; the previous frame waits for GPU idle before returning here.
        void* mappedVertices = nullptr;
        const VkResult mapResult = vkMapMemory(g_device, g_vertexMemory, 0, VK_WHOLE_SIZE, 0, &mappedVertices);
        if (mapResult == VK_SUCCESS) {
            auto* bytes = static_cast<unsigned char*>(mappedVertices);
            const size_t gridOffsetBytes = static_cast<size_t>(g_editorGridVertexOffset) * sizeof(Vertex);
            std::memcpy(bytes + gridOffsetBytes, g_editorGridVertices.data(),
                        g_editorGridVertices.size() * sizeof(Vertex));
            vkUnmapMemory(g_device, g_vertexMemory);
        } else {
            __android_log_print(ANDROID_LOG_WARN, "RuntimeVulkan",
                                "Skipping editor grid: vkMapMemory returned %d",
                                static_cast<int>(mapResult));
            g_editorGridVertices.clear();
        }
    } else {
        g_editorGridVertices.clear();
    }

    uint32_t imageIndex = 0;
    VkResult result = vkAcquireNextImageKHR(g_device, g_swapchain, 100000000,
                                            g_imageAvailableSemaphore, VK_NULL_HANDLE, &imageIndex);
    if (result != VK_SUCCESS && result != VK_SUBOPTIMAL_KHR) {
        if (result == VK_TIMEOUT || result == VK_NOT_READY) return result;
        *error = "vkAcquireNextImageKHR=" + std::to_string(result);
        return result;
    }
    const bool acquireSuboptimal = result == VK_SUBOPTIMAL_KHR;
    result = vkResetFences(g_device, 1, &g_submitFence);
    if (result != VK_SUCCESS) {
        *error = "vkResetFences=" + std::to_string(result);
        return result;
    }
    result = vkResetCommandBuffer(g_commandBuffer, 0);
    if (result != VK_SUCCESS) {
        *error = "vkResetCommandBuffer=" + std::to_string(result);
        return result;
    }

    VkCommandBufferBeginInfo beginInfo{ VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO };
    beginInfo.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    result = vkBeginCommandBuffer(g_commandBuffer, &beginInfo);
    if (result != VK_SUCCESS) {
        *error = "vkBeginCommandBuffer=" + std::to_string(result);
        return result;
    }
    VkClearValue clearValues[2]{};
    clearValues[0].color = { { 0.055f, 0.075f, 0.09f, 1.0f } };
    clearValues[1].depthStencil = { 1.0f, 0 };
    VkRenderPassBeginInfo renderPassBegin{ VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO };
    renderPassBegin.renderPass = g_renderPass;
    renderPassBegin.framebuffer = g_framebuffers[imageIndex];
    renderPassBegin.renderArea.extent = g_swapchainExtent;
    renderPassBegin.clearValueCount = 2;
    renderPassBegin.pClearValues = clearValues;
    vkCmdBeginRenderPass(g_commandBuffer, &renderPassBegin, VK_SUBPASS_CONTENTS_INLINE);
    vkCmdBindPipeline(g_commandBuffer, VK_PIPELINE_BIND_POINT_GRAPHICS, g_graphicsPipeline);
    const VkDeviceSize vertexOffset = 0;
    vkCmdBindVertexBuffers(g_commandBuffer, 0, 1, &g_vertexBuffer, &vertexOffset);
    VkViewport viewport{};
    viewport.width = static_cast<float>(g_swapchainExtent.width);
    viewport.height = static_cast<float>(g_swapchainExtent.height);
    viewport.minDepth = 0.0f;
    viewport.maxDepth = 1.0f;
    VkRect2D scissor{};
    scissor.extent = g_swapchainExtent;
    vkCmdSetViewport(g_commandBuffer, 0, 1, &viewport);
    vkCmdSetScissor(g_commandBuffer, 0, 1, &scissor);
    const Mat4 viewProjection = viewProjectionMatrix(
        g_camera, static_cast<float>(g_swapchainExtent.width) / std::max(g_swapchainExtent.height, 1u));
    struct PushConstants { float mvp[16]; float normalMatrix[12]; };
    static_assert(sizeof(PushConstants) == 112);
    for (const RuntimeObject& object : g_sceneObjects) {
        if (!object.visible || object.primitive < 0 || object.primitive > 2 ||
            std::abs(object.scaleX) < 1.0e-5f || std::abs(object.scaleY) < 1.0e-5f ||
            std::abs(object.scaleZ) < 1.0e-5f) continue;
        const MeshRange range = object.primitive == 1 ? g_sphereRange :
                                object.primitive == 2 ? g_planeRange : g_cubeRange;
        const Mat4 model = modelMatrix(object);
        const Mat4 mvp = multiply(viewProjection, model);
        PushConstants constants{};
        std::memcpy(constants.mvp, mvp.v, sizeof(mvp.v));
        const float inverseScaleSquared[] = {
            1.0f / (object.scaleX * object.scaleX),
            1.0f / (object.scaleY * object.scaleY),
            1.0f / (object.scaleZ * object.scaleZ),
        };
        for (uint32_t column = 0; column < 3; ++column) {
            const uint32_t modelColumn = column * 4;
            const uint32_t normalColumn = column * 4;
            const float reciprocalScaleSquared = inverseScaleSquared[column];
            for (uint32_t row = 0; row < 3; ++row) {
                constants.normalMatrix[normalColumn + row] =
                    model.v[modelColumn + row] * reciprocalScaleSquared;
            }
        }
        vkCmdPushConstants(g_commandBuffer, g_pipelineLayout, VK_SHADER_STAGE_VERTEX_BIT,
                           0, sizeof(constants), &constants);
        vkCmdDraw(g_commandBuffer, range.vertexCount, 1, range.firstVertex, 0);
    }
    if (!g_editorGridVertices.empty()) {
        PushConstants gridConstants{};
        std::memcpy(gridConstants.mvp, viewProjection.v, sizeof(viewProjection.v));
        gridConstants.normalMatrix[0] = 1.0f;
        gridConstants.normalMatrix[5] = 1.0f;
        gridConstants.normalMatrix[10] = 1.0f;
        vkCmdPushConstants(g_commandBuffer, g_pipelineLayout, VK_SHADER_STAGE_VERTEX_BIT,
                           0, sizeof(gridConstants), &gridConstants);
        vkCmdDraw(g_commandBuffer, static_cast<uint32_t>(g_editorGridVertices.size()), 1,
                  g_editorGridVertexOffset, 0);
    }
    vkCmdEndRenderPass(g_commandBuffer);
    result = vkEndCommandBuffer(g_commandBuffer);
    if (result != VK_SUCCESS) {
        *error = "vkEndCommandBuffer=" + std::to_string(result);
        return result;
    }

    const VkPipelineStageFlags waitStage = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
    VkSubmitInfo submitInfo{ VK_STRUCTURE_TYPE_SUBMIT_INFO };
    submitInfo.waitSemaphoreCount = 1;
    submitInfo.pWaitSemaphores = &g_imageAvailableSemaphore;
    submitInfo.pWaitDstStageMask = &waitStage;
    submitInfo.commandBufferCount = 1;
    submitInfo.pCommandBuffers = &g_commandBuffer;
    submitInfo.signalSemaphoreCount = 1;
    submitInfo.pSignalSemaphores = &g_renderFinishedSemaphore;
    result = vkQueueSubmit(g_graphicsQueue, 1, &submitInfo, g_submitFence);
    if (result != VK_SUCCESS) {
        *error = "vkQueueSubmit=" + std::to_string(result);
        return result;
    }
    result = vkWaitForFences(g_device, 1, &g_submitFence, VK_TRUE, UINT64_MAX);
    if (result != VK_SUCCESS) {
        *error = "vkWaitForFences=" + std::to_string(result);
        return result;
    }
    VkPresentInfoKHR presentInfo{ VK_STRUCTURE_TYPE_PRESENT_INFO_KHR };
    presentInfo.waitSemaphoreCount = 1;
    presentInfo.pWaitSemaphores = &g_renderFinishedSemaphore;
    presentInfo.swapchainCount = 1;
    presentInfo.pSwapchains = &g_swapchain;
    presentInfo.pImageIndices = &imageIndex;
    result = vkQueuePresentKHR(g_graphicsQueue, &presentInfo);
    if (result != VK_SUCCESS && result != VK_SUBOPTIMAL_KHR) {
        *error = "vkQueuePresentKHR=" + std::to_string(result);
        return result;
    }
    const bool presentSuboptimal = result == VK_SUBOPTIMAL_KHR;
    result = vkQueueWaitIdle(g_graphicsQueue);
    if (result != VK_SUCCESS) {
        *error = "vkQueueWaitIdle=" + std::to_string(result);
        return result;
    }
    ++g_frameCounter;
    const auto frameEnd = std::chrono::steady_clock::now();
    const double frameTimeMs = std::chrono::duration<double, std::milli>(frameEnd - frameStart).count();
    ++g_metricWindowFrames;
    g_metricWindowFrameTimeMs += frameTimeMs;
    const double metricWindowSeconds = std::chrono::duration<double>(
        frameEnd - g_metricWindowStart).count();
    if (metricWindowSeconds >= 1.0 && g_metricWindowFrames > 0) {
        g_measuredFps = static_cast<float>(g_metricWindowFrames / metricWindowSeconds);
        g_averageFrameTimeMs = static_cast<float>(g_metricWindowFrameTimeMs / g_metricWindowFrames);
        g_metricWindowFrames = 0;
        g_metricWindowFrameTimeMs = 0.0;
        g_metricWindowStart = frameEnd;
    }
    return acquireSuboptimal || presentSuboptimal ? VK_SUBOPTIMAL_KHR : result;
}

bool createAndRenderSwapchainLocked(std::string* error) {
    VkSurfaceCapabilitiesKHR capabilities{};
    VkResult result = vkGetPhysicalDeviceSurfaceCapabilitiesKHR(
        g_physicalDevice, g_surface, &capabilities);
    if (result != VK_SUCCESS) {
        *error = "vkGetPhysicalDeviceSurfaceCapabilitiesKHR=" + std::to_string(result);
        return false;
    }
    __android_log_print(ANDROID_LOG_INFO, "RuntimeVulkan",
                        "Surface capabilities: requested=%ux%u current=%ux%u window=%dx%d",
                        g_width, g_height, capabilities.currentExtent.width, capabilities.currentExtent.height,
                        g_window != nullptr ? ANativeWindow_getWidth(g_window) : 0,
                        g_window != nullptr ? ANativeWindow_getHeight(g_window) : 0);

    uint32_t formatCount = 0;
    result = vkGetPhysicalDeviceSurfaceFormatsKHR(g_physicalDevice, g_surface, &formatCount, nullptr);
    if (result != VK_SUCCESS || formatCount == 0) {
        *error = "surface has no formats";
        return false;
    }
    std::vector<VkSurfaceFormatKHR> formats(formatCount);
    result = vkGetPhysicalDeviceSurfaceFormatsKHR(g_physicalDevice, g_surface, &formatCount, formats.data());
    if (result != VK_SUCCESS) {
        *error = "vkGetPhysicalDeviceSurfaceFormatsKHR=" + std::to_string(result);
        return false;
    }
    VkSurfaceFormatKHR surfaceFormat = formats.front();
    for (const auto& candidate : formats) {
        if (candidate.format == VK_FORMAT_R8G8B8A8_UNORM &&
            candidate.colorSpace == VK_COLOR_SPACE_SRGB_NONLINEAR_KHR) {
            surfaceFormat = candidate;
            break;
        }
    }

    const bool extentUndefined = capabilities.currentExtent.width == UINT32_MAX ||
                                 capabilities.currentExtent.height == UINT32_MAX;
    VkExtent2D extent = capabilities.currentExtent;
    const uint32_t windowWidth = static_cast<uint32_t>(std::max(0, ANativeWindow_getWidth(g_window)));
    const uint32_t windowHeight = static_cast<uint32_t>(std::max(0, ANativeWindow_getHeight(g_window)));
    const uint32_t requestedWidth = g_width != 0 ? g_width : windowWidth;
    const uint32_t requestedHeight = g_height != 0 ? g_height : windowHeight;
    if (extentUndefined || (requestedWidth > 0 && requestedHeight > 0)) {
        // Android may lag currentExtent during TextureView resizing and scales mismatched swapchain images.
        extent.width = std::clamp(requestedWidth, capabilities.minImageExtent.width,
                                  capabilities.maxImageExtent.width);
        extent.height = std::clamp(requestedHeight, capabilities.minImageExtent.height,
                                   capabilities.maxImageExtent.height);
    }
    if (extent.width == 0 || extent.height == 0) {
        *error = "surface extent is zero";
        return false;
    }

    uint32_t imageCount = capabilities.minImageCount + 1;
    if (capabilities.maxImageCount > 0) imageCount = std::min(imageCount, capabilities.maxImageCount);
    if ((capabilities.supportedUsageFlags & VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT) == 0) {
        *error = "surface does not support color attachment usage";
        return false;
    }
    VkSwapchainCreateInfoKHR swapchainInfo{ VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR };
    swapchainInfo.surface = g_surface;
    swapchainInfo.minImageCount = imageCount;
    swapchainInfo.imageFormat = surfaceFormat.format;
    swapchainInfo.imageColorSpace = surfaceFormat.colorSpace;
    swapchainInfo.imageExtent = extent;
    swapchainInfo.imageArrayLayers = 1;
    swapchainInfo.imageUsage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
    swapchainInfo.imageSharingMode = VK_SHARING_MODE_EXCLUSIVE;
    swapchainInfo.preTransform = capabilities.currentTransform;
    const VkCompositeAlphaFlagBitsKHR compositeAlphaCandidates[] = {
        VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR,
        VK_COMPOSITE_ALPHA_PRE_MULTIPLIED_BIT_KHR,
        VK_COMPOSITE_ALPHA_POST_MULTIPLIED_BIT_KHR,
        VK_COMPOSITE_ALPHA_INHERIT_BIT_KHR,
    };
    for (const auto candidate : compositeAlphaCandidates) {
        if ((capabilities.supportedCompositeAlpha & candidate) != 0) {
            swapchainInfo.compositeAlpha = candidate;
            break;
        }
    }
    if (swapchainInfo.compositeAlpha == 0) {
        *error = "surface has no supported composite alpha mode";
        return false;
    }
    swapchainInfo.presentMode = VK_PRESENT_MODE_FIFO_KHR;
    swapchainInfo.clipped = VK_TRUE;
    result = vkCreateSwapchainKHR(g_device, &swapchainInfo, nullptr, &g_swapchain);
    if (result != VK_SUCCESS) {
        *error = "vkCreateSwapchainKHR=" + std::to_string(result);
        return false;
    }
    g_swapchainFormat = surfaceFormat.format;
    g_swapchainExtent = extent;

    uint32_t swapchainImageCount = 0;
    result = vkGetSwapchainImagesKHR(g_device, g_swapchain, &swapchainImageCount, nullptr);
    if (result != VK_SUCCESS || swapchainImageCount == 0) {
        *error = "swapchain returned no images";
        return false;
    }
    g_swapchainImages.resize(swapchainImageCount);
    result = vkGetSwapchainImagesKHR(g_device, g_swapchain, &swapchainImageCount, g_swapchainImages.data());
    if (result != VK_SUCCESS) {
        *error = "vkGetSwapchainImagesKHR=" + std::to_string(result);
        return false;
    }

    if (!createGraphicsResourcesLocked(error)) return false;

    VkCommandPoolCreateInfo poolInfo{ VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO };
    poolInfo.flags = VK_COMMAND_POOL_CREATE_TRANSIENT_BIT | VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
    poolInfo.queueFamilyIndex = g_graphicsQueueFamily;
    result = vkCreateCommandPool(g_device, &poolInfo, nullptr, &g_commandPool);
    if (result != VK_SUCCESS) {
        *error = "vkCreateCommandPool=" + std::to_string(result);
        return false;
    }
    VkCommandBufferAllocateInfo allocationInfo{ VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO };
    allocationInfo.commandPool = g_commandPool;
    allocationInfo.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
    allocationInfo.commandBufferCount = 1;
    result = vkAllocateCommandBuffers(g_device, &allocationInfo, &g_commandBuffer);
    if (result != VK_SUCCESS) {
        *error = "vkAllocateCommandBuffers=" + std::to_string(result);
        return false;
    }

    VkFenceCreateInfo fenceInfo{ VK_STRUCTURE_TYPE_FENCE_CREATE_INFO };
    fenceInfo.flags = VK_FENCE_CREATE_SIGNALED_BIT;
    result = vkCreateFence(g_device, &fenceInfo, nullptr, &g_submitFence);
    if (result != VK_SUCCESS) {
        *error = "vkCreateFence=" + std::to_string(result);
        return false;
    }

    VkSemaphoreCreateInfo semaphoreInfo{ VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO };
    result = vkCreateSemaphore(g_device, &semaphoreInfo, nullptr, &g_imageAvailableSemaphore);
    if (result != VK_SUCCESS) {
        *error = "vkCreateSemaphore(imageAvailable)=" + std::to_string(result);
        return false;
    }
    result = vkCreateSemaphore(g_device, &semaphoreInfo, nullptr, &g_renderFinishedSemaphore);
    if (result != VK_SUCCESS) {
        *error = "vkCreateSemaphore(renderFinished)=" + std::to_string(result);
        return false;
    }

    result = drawSceneFrameLocked(error);
    return result == VK_SUCCESS || result == VK_SUBOPTIMAL_KHR;
}

void destroyFrameResourcesLocked() {
    if (g_device == VK_NULL_HANDLE) return;
    vkDeviceWaitIdle(g_device);
    if (g_commandPool != VK_NULL_HANDLE) {
        vkDestroyCommandPool(g_device, g_commandPool, nullptr);
        g_commandPool = VK_NULL_HANDLE;
        g_commandBuffer = VK_NULL_HANDLE;
    }
    if (g_graphicsPipeline != VK_NULL_HANDLE) {
        vkDestroyPipeline(g_device, g_graphicsPipeline, nullptr);
        g_graphicsPipeline = VK_NULL_HANDLE;
    }
    if (g_pipelineLayout != VK_NULL_HANDLE) {
        vkDestroyPipelineLayout(g_device, g_pipelineLayout, nullptr);
        g_pipelineLayout = VK_NULL_HANDLE;
    }
    for (VkFramebuffer framebuffer : g_framebuffers) {
        if (framebuffer != VK_NULL_HANDLE) vkDestroyFramebuffer(g_device, framebuffer, nullptr);
    }
    g_framebuffers.clear();
    if (g_renderPass != VK_NULL_HANDLE) {
        vkDestroyRenderPass(g_device, g_renderPass, nullptr);
        g_renderPass = VK_NULL_HANDLE;
    }
    for (VkImageView view : g_depthImageViews) {
        if (view != VK_NULL_HANDLE) vkDestroyImageView(g_device, view, nullptr);
    }
    g_depthImageViews.clear();
    for (size_t i = 0; i < g_depthImages.size(); ++i) {
        if (g_depthImages[i] != VK_NULL_HANDLE) vkDestroyImage(g_device, g_depthImages[i], nullptr);
        if (i < g_depthMemories.size() && g_depthMemories[i] != VK_NULL_HANDLE) {
            vkFreeMemory(g_device, g_depthMemories[i], nullptr);
        }
    }
    g_depthImages.clear();
    g_depthMemories.clear();
    for (VkImageView view : g_swapchainImageViews) {
        if (view != VK_NULL_HANDLE) vkDestroyImageView(g_device, view, nullptr);
    }
    g_swapchainImageViews.clear();
    if (g_vertexBuffer != VK_NULL_HANDLE) {
        vkDestroyBuffer(g_device, g_vertexBuffer, nullptr);
        g_vertexBuffer = VK_NULL_HANDLE;
    }
    if (g_vertexMemory != VK_NULL_HANDLE) {
        vkFreeMemory(g_device, g_vertexMemory, nullptr);
        g_vertexMemory = VK_NULL_HANDLE;
    }
    g_editorGridVertexOffset = 0;
    g_editorGridVertices.clear();
    if (g_submitFence != VK_NULL_HANDLE) {
        vkDestroyFence(g_device, g_submitFence, nullptr);
        g_submitFence = VK_NULL_HANDLE;
    }
    if (g_imageAvailableSemaphore != VK_NULL_HANDLE) {
        vkDestroySemaphore(g_device, g_imageAvailableSemaphore, nullptr);
        g_imageAvailableSemaphore = VK_NULL_HANDLE;
    }
    if (g_renderFinishedSemaphore != VK_NULL_HANDLE) {
        vkDestroySemaphore(g_device, g_renderFinishedSemaphore, nullptr);
        g_renderFinishedSemaphore = VK_NULL_HANDLE;
    }
    if (g_swapchain != VK_NULL_HANDLE) {
        vkDestroySwapchainKHR(g_device, g_swapchain, nullptr);
        g_swapchain = VK_NULL_HANDLE;
    }
    g_swapchainImages.clear();
    g_swapchainFormat = VK_FORMAT_UNDEFINED;
    g_depthFormat = VK_FORMAT_UNDEFINED;
    g_swapchainExtent = {};
    g_fenceSubmitted = false;
}

void releaseSurfaceLocked() {
    g_debugNextFrameResult.store(VK_SUCCESS, std::memory_order_release);
    g_rendererStopReason.clear();
    if (g_device != VK_NULL_HANDLE) {
        const VkResult idleResult = vkDeviceWaitIdle(g_device);
        if (idleResult != VK_SUCCESS && idleResult != VK_ERROR_DEVICE_LOST) {
            __android_log_print(ANDROID_LOG_WARN, "RuntimeVulkan",
                                "vkDeviceWaitIdle during Surface teardown returned %d",
                                static_cast<int>(idleResult));
        }
        destroyFrameResourcesLocked();
        vkDestroyDevice(g_device, nullptr);
        g_device = VK_NULL_HANDLE;
        g_graphicsQueue = VK_NULL_HANDLE;
    }
    g_swapchainImages.clear();
    g_fenceSubmitted = false;
    g_resizeRequested = false;
    g_frameCounter = 0;
    g_metricWindowFrames = 0;
    g_metricWindowFrameTimeMs = 0.0;
    g_measuredFps = 0.0f;
    g_averageFrameTimeMs = 0.0f;
    g_metricWindowStart = std::chrono::steady_clock::now();
    g_gpuName.clear();
    g_gpuApiVersion = VK_API_VERSION_1_0;
    if (g_surface != VK_NULL_HANDLE && g_instance != VK_NULL_HANDLE) {
        vkDestroySurfaceKHR(g_instance, g_surface, nullptr);
        g_surface = VK_NULL_HANDLE;
    }
    if (g_instance != VK_NULL_HANDLE) {
        vkDestroyInstance(g_instance, nullptr);
        g_instance = VK_NULL_HANDLE;
    }
    g_physicalDevice = VK_NULL_HANDLE;
    g_graphicsQueueFamily = UINT32_MAX;
    if (g_window != nullptr) {
        ANativeWindow_release(g_window);
        g_window = nullptr;
    }
    g_width = 0;
    g_height = 0;
}

void renderLoop() {
    bool firstFrameLogged = false;
    while (g_renderRunning.load(std::memory_order_acquire)) {
        std::string error;
        bool retryAfterResize = false;
        {
            std::lock_guard<std::mutex> lock(g_mutex);
            if (!g_renderRunning.load(std::memory_order_relaxed)) break;
            if (g_resizeRequested) {
                if (g_width == 0 || g_height == 0) {
                    g_resizeRequested = false;
                    retryAfterResize = true;
                } else {
                    g_resizeRequested = false;
                    destroyFrameResourcesLocked();
                    if (!createAndRenderSwapchainLocked(&error)) {
                        destroyFrameResourcesLocked();
                        g_resizeRequested = g_width > 0 && g_height > 0;
                        retryAfterResize = true;
                        __android_log_print(ANDROID_LOG_WARN, "RuntimeVulkan",
                                            "Swapchain recreation failed; retrying: %s", error.c_str());
                    } else {
                        __android_log_print(ANDROID_LOG_INFO, "RuntimeVulkan",
                                            "Scene swapchain recreated at %ux%u",
                                            g_swapchainExtent.width, g_swapchainExtent.height);
                    }
                }
            } else if (g_device != VK_NULL_HANDLE && g_swapchain != VK_NULL_HANDLE &&
                       g_width > 0 && g_height > 0) {
                const VkResult injectedResult = static_cast<VkResult>(
                    g_debugNextFrameResult.exchange(VK_SUCCESS, std::memory_order_acq_rel));
                const VkResult result = injectedResult == VK_SUCCESS
                    ? drawSceneFrameLocked(&error)
                    : injectedResult;
                if (injectedResult != VK_SUCCESS) {
                    error = injectedResult == VK_ERROR_SURFACE_LOST_KHR
                        ? "Debug-injected VK_ERROR_SURFACE_LOST_KHR"
                        : "Debug-injected VK_ERROR_DEVICE_LOST";
                }
                if (result == VK_ERROR_OUT_OF_DATE_KHR || result == VK_SUBOPTIMAL_KHR) {
                    g_resizeRequested = true;
                } else if (result == VK_TIMEOUT || result == VK_NOT_READY) {
                    retryAfterResize = true;
                } else if (result == VK_ERROR_SURFACE_LOST_KHR) {
                    g_rendererStopReason = error;
                    __android_log_print(ANDROID_LOG_ERROR, "RuntimeVulkan",
                                        "%s; awaiting lifecycle reattach", error.c_str());
                    g_renderRunning.store(false, std::memory_order_release);
                } else if (result != VK_SUCCESS) {
                    g_rendererStopReason = error;
                    __android_log_print(ANDROID_LOG_ERROR, "RuntimeVulkan",
                                        "Native frame failed: %s", error.c_str());
                    g_renderRunning.store(false, std::memory_order_release);
                } else if (!firstFrameLogged) {
                    firstFrameLogged = true;
                    __android_log_print(ANDROID_LOG_INFO, "RuntimeVulkan",
                                        "Native continuous frame loop started");
                }
            }
        }
        std::this_thread::sleep_for(std::chrono::milliseconds(retryAfterResize ? 250 : 16));
    }
    __android_log_print(ANDROID_LOG_INFO, "RuntimeVulkan",
                        "Native continuous frame loop stopped after %llu frames",
                        static_cast<unsigned long long>(g_frameCounter));
}

void stopRenderThread() {
    g_renderRunning.store(false, std::memory_order_release);
    if (g_renderThread.joinable()) g_renderThread.join();
}
}

extern "C" JNIEXPORT jint JNICALL
Java_com_runtimevulkan_engine_EngineNativeRuntime_apiVersion(JNIEnv*, jclass) {
    return kAbiVersion;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_runtimevulkan_engine_EngineNativeRuntime_vulkanApiVersion(JNIEnv*, jclass) {
    uint32_t version = VK_API_VERSION_1_0;
    auto enumerate = reinterpret_cast<PFN_vkEnumerateInstanceVersion>(
        vkGetInstanceProcAddr(nullptr, "vkEnumerateInstanceVersion"));
    if (enumerate != nullptr) {
        uint32_t reported = VK_API_VERSION_1_0;
        if (enumerate(&reported) == VK_SUCCESS) version = reported;
    }
    return packVersion(version);
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_runtimevulkan_engine_EngineNativeRuntime_frameMetrics(JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const jfloat values[] = {
        g_measuredFps,
        g_averageFrameTimeMs,
        static_cast<jfloat>(g_frameCounter),
        static_cast<jfloat>(g_width),
        static_cast<jfloat>(g_height),
        static_cast<jfloat>(g_sceneObjects.size()),
    };
    constexpr jsize valueCount = 6;
    jfloatArray result = env->NewFloatArray(valueCount);
    if (result != nullptr) {
        env->SetFloatArrayRegion(result, 0, valueCount, values);
    }
    return result;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_runtimevulkan_engine_EngineNativeRuntime_runtimeDiagnostics(JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> lock(g_mutex);
    std::ostringstream report;
    report << "GPU=" << (g_gpuName.empty() ? "detached" : g_gpuName)
           << "; Vulkan=" << VK_API_VERSION_MAJOR(g_gpuApiVersion) << "."
           << VK_API_VERSION_MINOR(g_gpuApiVersion)
           << "; Surface=" << g_width << "x" << g_height
           << "; Swapchain=" << g_swapchainExtent.width << "x" << g_swapchainExtent.height
           << "; SceneObjects=" << g_sceneObjects.size()
           << "; Frames=" << g_frameCounter
           << "; Renderer=" << (g_renderRunning.load(std::memory_order_acquire) ? "running" : "stopped")
           << "; StopReason=" << (g_rendererStopReason.empty() ? "none" : g_rendererStopReason);
    return toJavaString(env, report.str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_runtimevulkan_engine_EngineNativeRuntime_attachSurface(JNIEnv* env, jclass, jobject surface) {
    stopRenderThread();
    std::lock_guard<std::mutex> lock(g_mutex);
    releaseSurfaceLocked();

    g_window = ANativeWindow_fromSurface(env, surface);
    if (g_window == nullptr) return toJavaString(env, "ERR|ANativeWindow_fromSurface failed");

    const char* extensions[] = { VK_KHR_SURFACE_EXTENSION_NAME, VK_KHR_ANDROID_SURFACE_EXTENSION_NAME };
    VkApplicationInfo appInfo{ VK_STRUCTURE_TYPE_APPLICATION_INFO };
    appInfo.pApplicationName = "RuntimeVulkan";
    appInfo.applicationVersion = VK_MAKE_VERSION(
        RUNTIME_ENGINE_VERSION_MAJOR, RUNTIME_ENGINE_VERSION_MINOR, RUNTIME_ENGINE_VERSION_PATCH);
    appInfo.pEngineName = "RuntimeVulkan";
    appInfo.engineVersion = VK_MAKE_VERSION(
        RUNTIME_ENGINE_VERSION_MAJOR, RUNTIME_ENGINE_VERSION_MINOR, RUNTIME_ENGINE_VERSION_PATCH);
    appInfo.apiVersion = VK_API_VERSION_1_0;

    VkInstanceCreateInfo createInfo{ VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO };
    createInfo.pApplicationInfo = &appInfo;
    createInfo.enabledExtensionCount = 2;
    createInfo.ppEnabledExtensionNames = extensions;
    VkResult result = vkCreateInstance(&createInfo, nullptr, &g_instance);
    if (result != VK_SUCCESS) {
        releaseSurfaceLocked();
        return toJavaString(env, "ERR|vkCreateInstance=" + std::to_string(result));
    }

    auto createAndroidSurface = reinterpret_cast<PFN_vkCreateAndroidSurfaceKHR>(
        vkGetInstanceProcAddr(g_instance, "vkCreateAndroidSurfaceKHR"));
    if (createAndroidSurface == nullptr) {
        releaseSurfaceLocked();
        return toJavaString(env, "ERR|vkCreateAndroidSurfaceKHR unavailable");
    }
    VkAndroidSurfaceCreateInfoKHR surfaceInfo{ VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR };
    surfaceInfo.window = g_window;
    result = createAndroidSurface(g_instance, &surfaceInfo, nullptr, &g_surface);
    if (result != VK_SUCCESS) {
        releaseSurfaceLocked();
        return toJavaString(env, "ERR|vkCreateAndroidSurfaceKHR=" + std::to_string(result));
    }

    uint32_t deviceCount = 0;
    result = vkEnumeratePhysicalDevices(g_instance, &deviceCount, nullptr);
    if (result != VK_SUCCESS || deviceCount == 0) {
        releaseSurfaceLocked();
        return toJavaString(env, "ERR|no Vulkan physical device");
    }
    std::vector<VkPhysicalDevice> devices(deviceCount);
    result = vkEnumeratePhysicalDevices(g_instance, &deviceCount, devices.data());
    if (result != VK_SUCCESS) {
        releaseSurfaceLocked();
        return toJavaString(env, "ERR|vkEnumeratePhysicalDevices=" + std::to_string(result));
    }

    std::ostringstream report;
    report << "OK|surface=" << g_width << "x" << g_height << "|gpus=";
    bool selectedDevice = false;
    for (uint32_t i = 0; i < deviceCount; ++i) {
        VkPhysicalDeviceProperties properties{};
        vkGetPhysicalDeviceProperties(devices[i], &properties);
        if (i != 0) report << ";";
        report << properties.deviceName << ":api="
               << VK_API_VERSION_MAJOR(properties.apiVersion) << "."
               << VK_API_VERSION_MINOR(properties.apiVersion);

        uint32_t queueCount = 0;
        vkGetPhysicalDeviceQueueFamilyProperties(devices[i], &queueCount, nullptr);
        std::vector<VkQueueFamilyProperties> queues(queueCount);
        vkGetPhysicalDeviceQueueFamilyProperties(devices[i], &queueCount, queues.data());
        uint32_t presentQueueFamily = UINT32_MAX;
        for (uint32_t q = 0; q < queueCount; ++q) {
            VkBool32 supported = VK_FALSE;
            if ((queues[q].queueFlags & VK_QUEUE_GRAPHICS_BIT) != 0 &&
                vkGetPhysicalDeviceSurfaceSupportKHR(devices[i], q, g_surface, &supported) == VK_SUCCESS &&
                supported == VK_TRUE) {
                presentQueueFamily = q;
                break;
            }
        }
        report << ":graphicsPresent=" << (presentQueueFamily != UINT32_MAX ? "yes" : "no");
        if (!selectedDevice && presentQueueFamily != UINT32_MAX) {
            const float priority = 1.0f;
            VkDeviceQueueCreateInfo queueInfo{ VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO };
            queueInfo.queueFamilyIndex = presentQueueFamily;
            queueInfo.queueCount = 1;
            queueInfo.pQueuePriorities = &priority;

            const char* deviceExtensions[] = { VK_KHR_SWAPCHAIN_EXTENSION_NAME };
            VkDeviceCreateInfo deviceInfo{ VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO };
            deviceInfo.queueCreateInfoCount = 1;
            deviceInfo.pQueueCreateInfos = &queueInfo;
            deviceInfo.enabledExtensionCount = 1;
            deviceInfo.ppEnabledExtensionNames = deviceExtensions;
            result = vkCreateDevice(devices[i], &deviceInfo, nullptr, &g_device);
            if (result != VK_SUCCESS) {
                releaseSurfaceLocked();
                return toJavaString(env, "ERR|vkCreateDevice=" + std::to_string(result));
            }
            g_physicalDevice = devices[i];
            g_gpuName = properties.deviceName;
            g_gpuApiVersion = properties.apiVersion;
            g_graphicsQueueFamily = presentQueueFamily;
            vkGetDeviceQueue(g_device, g_graphicsQueueFamily, 0, &g_graphicsQueue);

            uint32_t formatCount = 0;
            uint32_t presentModeCount = 0;
            VkResult formatResult = vkGetPhysicalDeviceSurfaceFormatsKHR(
                g_physicalDevice, g_surface, &formatCount, nullptr);
            VkResult modeResult = vkGetPhysicalDeviceSurfacePresentModesKHR(
                g_physicalDevice, g_surface, &presentModeCount, nullptr);
            if (formatResult != VK_SUCCESS || modeResult != VK_SUCCESS ||
                formatCount == 0 || presentModeCount == 0) {
                releaseSurfaceLocked();
                return toJavaString(env, "ERR|surface has no usable swapchain formats or present modes");
            }
            report << ":device=created:queue=" << g_graphicsQueueFamily
                   << ":formats=" << formatCount << ":presentModes=" << presentModeCount;
            std::string swapchainError;
            if (!createAndRenderSwapchainLocked(&swapchainError)) {
                releaseSurfaceLocked();
                return toJavaString(env, "ERR|swapchain=" + swapchainError);
            }
            report << ":swapchain=scene-renderer";
            selectedDevice = true;
        }
    }
    if (!selectedDevice) {
        releaseSurfaceLocked();
        return toJavaString(env, "ERR|no graphics queue that can present to Android surface");
    }
    g_resizeRequested = false;
    try {
        g_renderRunning.store(true, std::memory_order_release);
        g_renderThread = std::thread(renderLoop);
    } catch (...) {
        g_renderRunning.store(false, std::memory_order_release);
        releaseSurfaceLocked();
        return toJavaString(env, "ERR|failed to start native render thread");
    }
    report << ":continuous=started";
    return toJavaString(env, report.str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_runtimevulkan_engine_EngineNativeRuntime_resizeSurface(JNIEnv*, jclass, jint width, jint height) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_width = width > 0 ? static_cast<uint32_t>(width) : 0;
    g_height = height > 0 ? static_cast<uint32_t>(height) : 0;
    __android_log_print(ANDROID_LOG_INFO, "RuntimeVulkan", "Resize requested: %ux%u",
                        g_width, g_height);
    if (g_device != VK_NULL_HANDLE) g_resizeRequested = true;
}

extern "C" JNIEXPORT void JNICALL
Java_com_runtimevulkan_engine_EngineNativeRuntime_setScene(JNIEnv* env, jclass, jfloatArray objectData,
                                                       jfloatArray cameraData) {
    if (objectData == nullptr || cameraData == nullptr) return;
    const jsize objectValueCount = env->GetArrayLength(objectData);
    const jsize cameraValueCount = env->GetArrayLength(cameraData);
    if (objectValueCount < 0 || cameraValueCount < 9 || objectValueCount % 11 != 0) return;
    jfloat* objects = env->GetFloatArrayElements(objectData, nullptr);
    jfloat* camera = env->GetFloatArrayElements(cameraData, nullptr);
    if (objects == nullptr || camera == nullptr) {
        if (objects != nullptr) env->ReleaseFloatArrayElements(objectData, objects, JNI_ABORT);
        if (camera != nullptr) env->ReleaseFloatArrayElements(cameraData, camera, JNI_ABORT);
        return;
    }
    std::vector<RuntimeObject> parsed;
    parsed.reserve(static_cast<size_t>(objectValueCount / 11));
    for (jsize offset = 0; offset < objectValueCount; offset += 11) {
        RuntimeObject item{};
        item.primitive = static_cast<int>(objects[offset]);
        item.visible = objects[offset + 1] > 0.5f;
        item.x = objects[offset + 2]; item.y = objects[offset + 3]; item.z = objects[offset + 4];
        item.rotationX = objects[offset + 5]; item.rotationY = objects[offset + 6]; item.rotationZ = objects[offset + 7];
        item.scaleX = objects[offset + 8]; item.scaleY = objects[offset + 9]; item.scaleZ = objects[offset + 10];
        parsed.push_back(item);
    }
    RuntimeCamera parsedCamera{};
    parsedCamera.x = camera[0]; parsedCamera.y = camera[1]; parsedCamera.z = camera[2];
    parsedCamera.rotationX = camera[3]; parsedCamera.rotationY = camera[4]; parsedCamera.rotationZ = camera[5];
    parsedCamera.fov = camera[6]; parsedCamera.nearPlane = camera[7]; parsedCamera.farPlane = camera[8];
    parsedCamera.editorViewBasis = cameraValueCount >= 10 && camera[9] > 0.5f;
    if (parsedCamera.editorViewBasis && cameraValueCount >= 14) {
        parsedCamera.editorTargetX = camera[10];
        parsedCamera.editorTargetY = camera[11];
        parsedCamera.editorTargetZ = camera[12];
        parsedCamera.editorDistance = std::clamp(camera[13], 0.01f, 10000.0f);
    }
    env->ReleaseFloatArrayElements(objectData, objects, JNI_ABORT);
    env->ReleaseFloatArrayElements(cameraData, camera, JNI_ABORT);
    std::lock_guard<std::mutex> lock(g_mutex);
    g_sceneObjects = std::move(parsed);
    g_camera = parsedCamera;
}

extern "C" JNIEXPORT void JNICALL
Java_com_runtimevulkan_engine_EngineNativeRuntime_detachSurface(JNIEnv*, jclass) {
    stopRenderThread();
    std::lock_guard<std::mutex> lock(g_mutex);
    releaseSurfaceLocked();
}

namespace {
jboolean injectRendererResultForTest(VkResult result) {
#if !defined(NDEBUG)
    if (!g_renderRunning.load(std::memory_order_acquire)) return JNI_FALSE;
    int expected = VK_SUCCESS;
    return g_debugNextFrameResult.compare_exchange_strong(
        expected, static_cast<int>(result), std::memory_order_acq_rel)
        ? JNI_TRUE
        : JNI_FALSE;
#else
    (void)result;
    return JNI_FALSE;
#endif
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_runtimevulkan_engine_EngineNativeRuntime_injectSurfaceLostForTest(JNIEnv*, jclass) {
    return injectRendererResultForTest(VK_ERROR_SURFACE_LOST_KHR);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_runtimevulkan_engine_EngineNativeRuntime_injectDeviceLostForTest(JNIEnv*, jclass) {
    return injectRendererResultForTest(VK_ERROR_DEVICE_LOST);
}
