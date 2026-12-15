// node_bridge.cpp - JNI bridge that starts the embedded Node.js runtime
// (nodejs-mobile libnode.so, Node 18.20.4) inside the Android app process.
//
// Java side: com.therajesh.agent.NodeBridge
//   System.loadLibrary("node");        // libnode.so (prebuilt, nodejs-mobile)
//   System.loadLibrary("nodebridge");  // this file -> libnodebridge.so
//   native int startNodeWithArguments(String[] args);  // BLOCKS until Node exits
//   native void setEnv(String name, String value);
//   native boolean redirectStdio(String logFilePath);
//
// Hard rule of nodejs-mobile: node::Start() can run only ONCE per process and
// cannot be restarted after it returns. Run it in a dedicated ":node" process
// (see README.md) so stopping/restarting the bot = killing that process only.
#include <jni.h>
#include <node/node.h>

#include <atomic>
#include <cstdlib>
#include <cstring>
#include <fcntl.h>
#include <string>
#include <unistd.h>
#include <vector>

namespace {
std::atomic<bool> g_started{false};
}  // namespace

extern "C" JNIEXPORT jint JNICALL
Java_com_therajesh_agent_NodeBridge_startNodeWithArguments(JNIEnv* env, jclass /*clazz*/,
                                                           jobjectArray args) {
  if (g_started.exchange(true)) {
    // Second call in the same process: Node cannot be restarted in-process.
    return -1;
  }
  const jsize argc = env->GetArrayLength(args);
  if (argc <= 0) return -2;

  // Copy every argument into ONE contiguous buffer (libuv expects argv memory
  // to stay valid and contiguous for the whole run - same as the official
  // nodejs-mobile Android sample).
  std::vector<std::string> strings;
  strings.reserve(argc);
  size_t total = 0;
  for (jsize i = 0; i < argc; i++) {
    auto jstr = static_cast<jstring>(env->GetObjectArrayElement(args, i));
    const char* utf = jstr ? env->GetStringUTFChars(jstr, nullptr) : nullptr;
    strings.emplace_back(utf ? utf : "");
    if (utf) env->ReleaseStringUTFChars(jstr, utf);
    if (jstr) env->DeleteLocalRef(jstr);
    total += strings.back().size() + 1;
  }
  std::vector<char> buffer(total);
  std::vector<char*> argv(argc + 1);
  char* p = buffer.data();
  for (jsize i = 0; i < argc; i++) {
    argv[i] = p;
    std::memcpy(p, strings[i].c_str(), strings[i].size() + 1);
    p += strings[i].size() + 1;
  }
  argv[argc] = nullptr;

  // Blocks until the JS event loop empties or process.exit() is called.
  // Our main.js keeps timers/sockets open forever, so in practice this only
  // returns on a fatal JS error or an explicit stop command (process.exit).
  return node::Start(static_cast<int>(argc), argv.data());
}

extern "C" JNIEXPORT void JNICALL
Java_com_therajesh_agent_NodeBridge_setEnv(JNIEnv* env, jclass /*clazz*/, jstring name,
                                           jstring value) {
  const char* n = env->GetStringUTFChars(name, nullptr);
  const char* v = value ? env->GetStringUTFChars(value, nullptr) : nullptr;
  if (n) {
    if (v) setenv(n, v, 1);
    else unsetenv(n);
  }
  if (n) env->ReleaseStringUTFChars(name, n);
  if (v) env->ReleaseStringUTFChars(value, v);
}

// Send native stdout/stderr (Node console.log, V8 fatal errors) to a file in
// the app files dir, so failures are visible without logcat/adb.
extern "C" JNIEXPORT jboolean JNICALL
Java_com_therajesh_agent_NodeBridge_redirectStdio(JNIEnv* env, jclass /*clazz*/, jstring path) {
  const char* p = env->GetStringUTFChars(path, nullptr);
  if (!p) return JNI_FALSE;
  int fd = open(p, O_WRONLY | O_CREAT | O_APPEND, 0600);
  env->ReleaseStringUTFChars(path, p);
  if (fd < 0) return JNI_FALSE;
  dup2(fd, STDOUT_FILENO);
  dup2(fd, STDERR_FILENO);
  if (fd > STDERR_FILENO) close(fd);
  setvbuf(stdout, nullptr, _IOLBF, 0);
  setvbuf(stderr, nullptr, _IONBF, 0);
  return JNI_TRUE;
}
